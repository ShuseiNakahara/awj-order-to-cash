"""OAuth 2.0 の認証方式に共通する、トークンの取得とキャッシュ。"""

from __future__ import annotations

import time
from collections.abc import Callable
from typing import NotRequired, TypedDict

import httpx

from o2c.transport import AuthenticationError, read, send


class Grant(TypedDict):
    access_token: str
    expires_in: NotRequired[int]
    refresh_token: NotRequired[str]


class InvalidGrant(AuthenticationError):
    """認可コードかリフレッシュトークンが、無効であるか、有効期限が切れている。"""


class AuthorizationServer:
    """OpenID Connect の設定情報に従い、Keycloak を呼び出す。"""

    def __init__(self, discovery_url: str, http: httpx.Client) -> None:
        self._discovery_url = discovery_url
        self._http = http
        self._metadata: dict[str, str] = {}

    def metadata(self, name: str) -> str:
        if not self._metadata:
            r = send(lambda: self._http.get(self._discovery_url))
            if r.status_code != 200:
                raise AuthenticationError(describe("GET", self._discovery_url, r))
            self._metadata = read(r, dict[str, str])
        return self._metadata[name]

    def grant(
        self, data: Callable[[], dict[str, str]], auth: httpx.Auth | None = None
    ) -> Grant:
        """トークンを取得する。data は、再試行のたびに呼び出す。"""
        url = self.metadata("token_endpoint")
        r = send(lambda: self._http.post(url, data=data(), auth=auth or httpx.Auth()))
        if r.status_code != 200:
            invalid = r.status_code == 400 and '"invalid_grant"' in r.text
            error = InvalidGrant if invalid else AuthenticationError
            raise error(describe("POST", url, r))
        return read(r, Grant)


class CachedToken:
    """fetch で取得したアクセストークンを、有効期限の直前までキャッシュする。"""

    def __init__(self, fetch: Callable[[], Grant]) -> None:
        self._fetch = fetch
        self._access_token = ""
        self._expires_at = 0.0

    def headers(self, refresh: bool) -> dict[str, str]:
        """認証ヘッダーを返す。refresh が真の場合は、キャッシュしたトークンを使用しない。"""
        if refresh or time.monotonic() > self._expires_at - 30:
            grant = self._fetch()
            self._access_token = grant["access_token"]
            self._expires_at = time.monotonic() + grant.get("expires_in", 300)
        return {"Authorization": f"Bearer {self._access_token}"}


def describe(method: str, url: str, r: httpx.Response) -> str:
    return f"{method} {url} -> {r.status_code}: {r.text[:300]}"
