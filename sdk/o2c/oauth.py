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
    """OpenID Connect の設定情報から、Keycloak のエンドポイントを取得して呼び出す。"""

    def __init__(self, discovery_url: str, http: httpx.Client) -> None:
        self._discovery_url = discovery_url
        self._http = http
        self._endpoints: dict[str, str] = {}

    def endpoint(self, name: str) -> str:
        if not self._endpoints:
            r = send(lambda: self._http.get(self._discovery_url))
            if r.status_code != 200:
                raise AuthenticationError(_describe("GET", self._discovery_url, r))
            self._endpoints = read(r, dict[str, str])
        return self._endpoints[name]

    def grant(self, data: dict[str, str], auth: httpx.Auth | None = None) -> Grant:
        url = self.endpoint("token_endpoint")
        r = send(lambda: self._http.post(url, data=data, auth=auth or httpx.Auth()))
        if r.status_code != 200:
            invalid = r.status_code == 400 and '"invalid_grant"' in r.text
            error = InvalidGrant if invalid else AuthenticationError
            raise error(_describe("POST", url, r))
        return read(r, Grant)


class CachedToken:
    """fetch で取得したアクセストークンを、有効期限の直前までキャッシュする。"""

    def __init__(self, fetch: Callable[[], Grant]) -> None:
        self._fetch = fetch
        self._access_token = ""
        self._expires_at = 0.0

    def headers(self, *, refresh: bool = False) -> dict[str, str]:
        if refresh or time.monotonic() > self._expires_at - 30:
            grant = self._fetch()
            self._access_token = grant["access_token"]
            self._expires_at = time.monotonic() + grant.get("expires_in", 300)
        return {"Authorization": f"Bearer {self._access_token}"}


def _describe(method: str, url: str, r: httpx.Response) -> str:
    return f"{method} {url} -> {r.status_code}: {r.text[:300]}"
