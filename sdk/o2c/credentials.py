"""認証方式。設定から利用できる方式を順に試し、最初に成立したものを使用する (docs/auth.md)。"""

from __future__ import annotations

import time
from collections.abc import Callable

import httpx

from o2c.config import Config
from o2c.transport import AuthenticationError, Credentials, send


class StaticToken:
    """取得済みのアクセストークン。有効期限が切れても更新できない。"""

    def __init__(self, token: str) -> None:
        self._token = token

    def headers(self, *, refresh: bool = False) -> dict[str, str]:
        return {"Authorization": f"Bearer {self._token}"}


class ClientCredentials:
    """OAuth 2.0 のクライアントクレデンシャルズグラント。有効期限の直前までトークンをキャッシュする。"""

    def __init__(
        self,
        discovery_url: str,
        client_id: str,
        client_secret: str,
        http: httpx.Client,
    ) -> None:
        self._discovery_url = discovery_url
        self._auth = (client_id, client_secret)
        self._http = http
        self._token_url: str | None = None
        self._access_token = ""
        self._expires_at = 0.0

    def headers(self, *, refresh: bool = False) -> dict[str, str]:
        if refresh or time.monotonic() > self._expires_at - 30:
            self._fetch()
        return {"Authorization": f"Bearer {self._access_token}"}

    def _fetch(self) -> None:
        if self._token_url is None:
            r = send(lambda: self._http.get(self._discovery_url))
            if r.status_code != 200:
                raise _failure("GET", self._discovery_url, r)
            self._token_url = str(r.json()["token_endpoint"])
        url = self._token_url
        r = send(
            lambda: self._http.post(
                url, data={"grant_type": "client_credentials"}, auth=self._auth
            )
        )
        if r.status_code != 200:
            raise _failure("POST", url, r)
        grant = r.json()
        self._access_token = grant["access_token"]
        self._expires_at = time.monotonic() + grant.get("expires_in", 300)


def _failure(method: str, url: str, r: httpx.Response) -> AuthenticationError:
    return AuthenticationError(f"{method} {url} -> {r.status_code}: {r.text[:300]}")


def _token(cfg: Config, http: httpx.Client) -> Credentials | None:
    return None if cfg.token is None else StaticToken(cfg.token)


def _oauth_m2m(cfg: Config, http: httpx.Client) -> Credentials | None:
    if cfg.client_id is None or cfg.client_secret is None:
        return None
    return ClientCredentials(cfg.discovery_url, cfg.client_id, cfg.client_secret, http)


_STRATEGIES: dict[str, Callable[[Config, httpx.Client], Credentials | None]] = {
    # 試す順に並べる
    "token": _token,
    "oauth-m2m": _oauth_m2m,
}


def default_credentials(cfg: Config, http: httpx.Client) -> Credentials:
    for auth_type, strategy in _STRATEGIES.items():
        if cfg.auth_type in (None, auth_type):
            credentials = strategy(cfg, http)
            if credentials is not None:
                return credentials
    raise ValueError(
        f"cannot configure credentials for auth_type={cfg.auth_type or 'default'} "
        f"(available: {', '.join(_STRATEGIES)}). {cfg.describe()}"
    )
