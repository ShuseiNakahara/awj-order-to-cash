"""HTTP の通信。認証ヘッダーの付与、再試行、エラーの変換、ページの取得を行う。"""

from __future__ import annotations

import logging
import time
import uuid
from collections.abc import Callable, Iterator, Mapping
from dataclasses import dataclass
from functools import partial
from typing import Any, Generic, NotRequired, Protocol, TypedDict, TypeVar, cast

import httpx

log = logging.getLogger(__name__)
T = TypeVar("T")
Body = Mapping[str, Any]


class _Page(TypedDict):
    nextPageToken: NotRequired[str]


class ApiError(Exception):
    def __init__(self, method: str, path: str, status: int, problem: object) -> None:
        self.status, self.problem = status, problem
        detail = problem.get("detail") if isinstance(problem, dict) else problem
        super().__init__(f"{method} {path} -> {status}: {detail}")


class AuthenticationError(Exception):
    """トークンを取得できない。API が要求を拒否した場合の ApiError とは区別する。"""


class Credentials(Protocol):
    """認証方式の違いを隠す境界。通信の処理は、どの方式でもこのメソッドだけを呼び出す。"""

    def headers(self, *, refresh: bool = False) -> dict[str, str]:
        """認証ヘッダーを返す。refresh を指定した場合は、キャッシュしたトークンを使用しない。"""
        ...


@dataclass(frozen=True)
class Resource(Generic[T]):
    """リソースと、更新時に If-Match で送信する ETag。"""

    body: T
    _etag: str | None

    @property
    def etag(self) -> str:
        """作成の再送で以前の応答が返った場合は ETag がないため、get で取得し直す必要がある。"""
        if self._etag is None:
            raise ValueError("the response has no ETag; get the resource first")
        return self._etag


def send(call: Callable[[], httpx.Response], attempts: int = 6) -> httpx.Response:
    """一時的な障害の場合に、間隔を延ばしながら再試行する。"""
    delay = 0.5
    for i in range(attempts):
        try:
            r = call()
        except (
            httpx.NetworkError,
            httpx.TimeoutException,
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
                float(retry_after) if retry_after and retry_after.isdigit() else delay
            )
            log.warning("HTTP %s; retrying in %.1fs", r.status_code, delay)
        time.sleep(delay)
        delay = min(delay * 2, 30)
    raise AssertionError("unreachable")


class ApiClient:
    def __init__(
        self, base_url: str, credentials: Credentials, http: httpx.Client
    ) -> None:
        self._base = base_url
        self._credentials = credentials
        self._http = http

    def request(
        self,
        method: str,
        path: str,
        *,
        json: Body | None = None,
        params: Mapping[str, str | int | None] | None = None,
        headers: Mapping[str, str] | None = None,
    ) -> httpx.Response:
        query = {k: v for k, v in (params or {}).items() if v is not None}
        for refresh in (False, True):
            r = send(
                partial(
                    self._http.request,
                    method,
                    self._base + path,
                    json=json,
                    params=query,
                    headers={
                        **(headers or {}),
                        **self._credentials.headers(refresh=refresh),
                    },
                )
            )
            if r.status_code != 401:
                break
        if not r.is_success:
            is_json = "json" in r.headers.get("content-type", "")
            problem = r.json() if r.content and is_json else r.text[:300]
            raise ApiError(method, path, r.status_code, problem)
        return r

    def get(self, name: str, shape: type[T]) -> Resource[T]:
        return resource(self.request("GET", f"/{name}"), shape)

    def create(
        self,
        path: str,
        body: Body,
        idempotency_key: str | None,
        **params: str,
    ) -> httpx.Response:
        """値が None の項目を除いて POST する。キーを省略した場合も、通信の再試行では同じキーを送信する。"""
        return self.request(
            "POST",
            path,
            json={k: v for k, v in body.items() if v is not None},
            params=params,
            headers={"Idempotency-Key": idempotency_key or str(uuid.uuid4())},
        )

    def update(self, name: str, shape: type[T], patch: Body, etag: str) -> Resource[T]:
        headers = {"If-Match": etag, "Content-Type": "application/merge-patch+json"}
        return resource(
            self.request("PATCH", f"/{name}", json=patch, headers=headers), shape
        )

    def act(
        self,
        name: str,
        action: str,
        shape: type[T],
        etag: str,
        body: Body | None = None,
    ) -> Resource[T]:
        """状態を遷移させる独自の操作 (AIP-136)。"""
        return resource(
            self.request(
                "POST", f"/{name}:{action}", json=body, headers={"If-Match": etag}
            ),
            shape,
        )

    def list(
        self, collection: str, shape: type[T], **params: str | None
    ) -> Iterator[T]:
        """すべてのページの要素を順に返す。"""
        token: str | None = None
        while True:
            r = self.request(
                "GET",
                f"/{collection}",
                params={"pageToken": token, "pageSize": 200, **params},
            )
            yield from read(r, dict[str, list[T]])[collection]
            token = read(r, _Page).get("nextPageToken")
            if token is None:
                return


def resource(r: httpx.Response, shape: type[T]) -> Resource[T]:
    return Resource(read(r, shape), r.headers.get("ETag"))


def read(r: httpx.Response, shape: type[T]) -> T:
    """本文の型を指定する。実行時には検証しない。検証は API の契約テストで行う。"""
    return cast(T, r.json())
