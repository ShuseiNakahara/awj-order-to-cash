"""Thin client for the O2C API, one OAuth2 client per business desk.

* Tokens come from the client-credentials grant and are cached until shortly
  before they expire.
* Creating POSTs carry an Idempotency-Key derived (UUIDv5) from the run id and
  a business key, so re-running a simulated day replays instead of duplicating.
* State transitions read the resource first and send its ETag as If-Match;
  a transition that already happened is skipped, which also makes replays safe.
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
    # desk → (client id, env var holding its secret)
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
    """A response. The body is an object, so that it cannot be read without naming its shape (o2csim.model)."""

    body: object
    etag: str | None
    status: int

    def read(self, shape: type[T]) -> T:
        return cast(T, self.body)

    def items(self, shape: type[T]) -> list[T]:
        return self.read(dict[str, list[T]])["items"]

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

    # ------------------------------------------------------------ auth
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

    # ------------------------------------------------------------ transport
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
        ok: tuple[int, ...] = (200, 201, 202, 204),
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

    # ------------------------------------------------------------ verbs
    def key(self, business_key: str) -> str:
        return str(uuid.uuid5(self.ns, business_key))

    def get(self, desk: str, path: str, **params: str | int | None) -> Doc:
        return self.request(
            desk, "GET", path, params={k: v for k, v in params.items() if v is not None}
        )

    def create(
        self, desk: str, path: str, body: dict[str, Any], business_key: str
    ) -> Doc:
        return self.request(
            desk,
            "POST",
            path,
            json=body,
            headers={"Idempotency-Key": self.key(business_key)},
        )

    def put(self, desk: str, path: str, body: dict[str, Any]) -> Doc:
        return self.request(desk, "PUT", path, json=body)

    def act(
        self,
        desk: str,
        resource: str,
        action: str,
        body: dict[str, Any] | None = None,
        *,
        skip_if: Callable[[dict[str, Any]], bool] | None = None,
    ) -> Doc | None:
        """GET resource, then POST resource:action with If-Match. Returns None when skip_if says it is done."""
        for attempt in (0, 1, 2):
            cur = self.get(desk, resource)
            if skip_if and skip_if(cur.read(dict[str, Any])):
                return None
            try:
                return self.request(
                    desk,
                    "POST",
                    f"{resource}:{action}",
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
            cur = self.get(desk, resource)
            try:
                return self.request(
                    desk,
                    "PATCH",
                    resource,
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
        self, desk: str, path: str, shape: type[T], **params: str | int | None
    ) -> Iterator[T]:
        cursor: str | None = None
        while True:
            doc = self.get(desk, path, cursor=cursor, limit=200, **params)
            yield from doc.items(shape)
            cursor = doc.read(Page).get("nextCursor")
            if cursor is None:
                return
