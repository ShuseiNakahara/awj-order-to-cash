"""O2C API の薄いクライアント。部門ごとに 1 つの OAuth2 クライアントを使用する。

* トークンはクライアントクレデンシャルズグラントで取得し、有効期限の直前までキャッシュする。
* 作成の POST には、実行 ID と業務キーから導出した Idempotency-Key (UUIDv5) を付ける。
  同じ日を再度シミュレートしても、重複して作成されず、以前の応答が返る。
* 状態遷移では、先にリソースを取得し、その ETag を If-Match で送信する。
  完了済みの遷移は省略するため、再実行しても安全である。
"""

from __future__ import annotations

import logging
import time
import uuid
from collections.abc import Callable, Iterator
from dataclasses import dataclass
from functools import partial
from typing import Any, TypeVar, cast

import httpx

from o2csim.model import Page, TokenResponse

log = logging.getLogger(__name__)
T = TypeVar("T")

DESKS = {
    # 部門 → (クライアント ID、シークレットを保持する環境変数)
    "product": ("sim-product-desk", "SIM_PRODUCT_DESK_SECRET"),
    "sales": ("sim-sales-desk", "SIM_SALES_DESK_SECRET"),
    "credit": ("sim-credit-desk", "SIM_CREDIT_DESK_SECRET"),
    "warehouse": ("sim-warehouse", "SIM_WAREHOUSE_SECRET"),
    "billing": ("sim-billing", "SIM_BILLING_SECRET"),
    "ar": ("sim-ar", "SIM_AR_SECRET"),
    "finance": ("sim-finance", "SIM_FINANCE_SECRET"),
}


class ApiError(Exception):
    def __init__(self, method: str, path: str, status: int, problem: object) -> None:
        self.status, self.problem = status, problem
        detail = problem.get("detail") if isinstance(problem, dict) else problem
        super().__init__(f"{method} {path} -> {status}: {detail}")


@dataclass
class Doc:
    """レスポンス。本文は object 型とし、構造 (o2csim.model) を指定しないと読み取れないようにする。"""

    body: object
    etag: str | None
    status: int

    def read(self, shape: type[T]) -> T:
        return cast(T, self.body)

    def if_match(self) -> dict[str, str]:
        if self.etag is None:
            raise AssertionError("the resource has no ETag")
        return {"If-Match": self.etag}


class Api:
    def __init__(
        self,
        base_url: str,
        token_url: str,
        secrets: dict[str, str],
        run_id: str,
        timeout: float = 30.0,
    ) -> None:
        self.base = base_url.rstrip("/")
        self.token_url = token_url
        self.secrets = secrets
        self.ns = uuid.uuid5(uuid.NAMESPACE_URL, f"urn:awj:o2csim:{run_id}")
        self.http = httpx.Client(timeout=timeout)
        self._tokens: dict[str, tuple[str, float]] = {}
        self.calls = 0

    def close(self) -> None:
        self.http.close()

    # ------------------------------------------------------------ 認証
    def _token(self, desk: str, force: bool = False) -> str:
        tok = self._tokens.get(desk)
        if tok and not force and tok[1] > time.monotonic() + 30:
            return tok[0]
        client_id, _ = DESKS[desk]
        r = self._send(
            lambda: self.http.post(
                self.token_url,
                data={"grant_type": "client_credentials"},
                auth=(client_id, self.secrets[desk]),
            )
        )
        if r.status_code != 200:
            raise ApiError("POST", self.token_url, r.status_code, r.text[:300])
        grant = cast(TokenResponse, r.json())
        self._tokens[desk] = (
            grant["access_token"],
            time.monotonic() + grant.get("expires_in", 300),
        )
        return grant["access_token"]

    # ----------------------------------------------------------------- 通信
    @staticmethod
    def _send(fn: Callable[[], httpx.Response], attempts: int = 6) -> httpx.Response:
        delay = 0.5
        for i in range(attempts):
            try:
                r = fn()
            except (
                httpx.ConnectError,
                httpx.ReadTimeout,
                httpx.RemoteProtocolError,
            ) as e:
                if i == attempts - 1:
                    raise
                log.warning("transport error %s; retrying in %.1fs", e, delay)
            else:
                if r.status_code not in (429, 502, 503, 504) or i == attempts - 1:
                    return r
                retry_after = r.headers.get("Retry-After")
                delay = (
                    float(retry_after)
                    if retry_after and retry_after.isdigit()
                    else delay
                )
                log.warning("HTTP %s; retrying in %.1fs", r.status_code, delay)
            time.sleep(delay)
            delay = min(delay * 2, 30)
        raise AssertionError("unreachable")

    def request(
        self,
        desk: str,
        method: str,
        path: str,
        *,
        json: object = None,
        params: dict[str, str | int] | None = None,
        headers: dict[str, str] | None = None,
        ok: tuple[int, ...] = (200, 201),
    ) -> Doc:
        url = self.base + path
        for attempt in (0, 1):
            h = {
                "Authorization": f"Bearer {self._token(desk, force=attempt == 1)}",
                **(headers or {}),
            }
            if json is not None and "Content-Type" not in h:
                h["Content-Type"] = "application/json"
            r = self._send(
                partial(
                    self.http.request, method, url, json=json, params=params, headers=h
                )
            )
            self.calls += 1
            if r.status_code == 401 and attempt == 0:
                continue
            break
        body = (
            r.json()
            if r.content and "json" in r.headers.get("content-type", "")
            else {}
        )
        if r.status_code not in ok:
            raise ApiError(method, path, r.status_code, body or r.text[:300])
        return Doc(body, r.headers.get("ETag"), r.status_code)

    # ---------------------------------------------------- HTTP メソッド
    def key(self, business_key: str) -> str:
        return str(uuid.uuid5(self.ns, business_key))

    def get(self, desk: str, path: str, **params: str | int | None) -> Doc:
        return self.request(
            desk, "GET", path, params={k: v for k, v in params.items() if v is not None}
        )

    def create(
        self,
        desk: str,
        path: str,
        body: dict[str, Any],
        business_key: str,
        **params: str | int,
    ) -> Doc:
        return self.request(
            desk,
            "POST",
            path,
            json={k: v for k, v in body.items() if v is not None},
            params=params,
            headers={"Idempotency-Key": self.key(business_key)},
        )

    def act(
        self,
        desk: str,
        resource: str,
        action: str,
        body: dict[str, Any] | None = None,
        *,
        skip_if: Callable[[dict[str, Any]], bool] | None = None,
    ) -> Doc | None:
        """リソース (例: salesOrders/SO-1) を GET し、If-Match を付けて resource:action に POST する。skip_if が完了済みと判定した場合は None を返す。"""
        for attempt in (0, 1, 2):
            cur = self.get(desk, f"/{resource}")
            if skip_if and skip_if(cur.read(dict[str, Any])):
                return None
            try:
                return self.request(
                    desk,
                    "POST",
                    f"/{resource}:{action}",
                    json=body if body is not None else {},
                    headers=cur.if_match(),
                )
            except ApiError as e:
                if e.status == 412 and attempt < 2:
                    continue
                raise
        return None

    def patch(self, desk: str, resource: str, body: dict[str, Any]) -> Doc:
        for attempt in (0, 1, 2):
            cur = self.get(desk, f"/{resource}")
            try:
                return self.request(
                    desk,
                    "PATCH",
                    f"/{resource}",
                    json=body,
                    headers={
                        **cur.if_match(),
                        "Content-Type": "application/merge-patch+json",
                    },
                )
            except ApiError as e:
                if e.status == 412 and attempt < 2:
                    continue
                raise
        raise AssertionError("unreachable")

    def pages(
        self, desk: str, collection: str, shape: type[T], **params: str | int | None
    ) -> Iterator[T]:
        token: str | None = None
        while True:
            doc = self.get(
                desk, f"/{collection}", pageToken=token, pageSize=200, **params
            )
            yield from doc.read(dict[str, list[T]])[collection]
            token = doc.read(Page).get("nextPageToken")
            if token is None:
                return
