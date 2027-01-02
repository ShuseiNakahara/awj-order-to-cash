"""認証方式。設定から利用できる方式を順に試し、最初に成立したものを使用する (docs/auth.md)。"""

from __future__ import annotations

from collections.abc import Callable

import httpx

from o2c.browser import ExternalBrowser
from o2c.config import Config
from o2c.oauth import AuthorizationServer, CachedToken
from o2c.transport import Credentials


class StaticToken:
    """取得済みのアクセストークン。有効期限が切れても更新できない。"""

    def __init__(self, token: str) -> None:
        self._token = token

    def headers(self, *, refresh: bool = False) -> dict[str, str]:
        return {"Authorization": f"Bearer {self._token}"}


def _token(cfg: Config, http: httpx.Client) -> Credentials | None:
    return None if cfg.token is None else StaticToken(cfg.token)


def _oauth_m2m(cfg: Config, http: httpx.Client) -> Credentials | None:
    if cfg.client_id is None or cfg.client_secret is None:
        return None
    server = AuthorizationServer(cfg.discovery_url, http)
    auth = httpx.BasicAuth(cfg.client_id, cfg.client_secret)
    return CachedToken(lambda: server.grant({"grant_type": "client_credentials"}, auth))


def _external_browser(cfg: Config, http: httpx.Client) -> Credentials | None:
    # 無人のプログラムがログインを待ち続けないように、明示した場合だけ使用する
    if cfg.auth_type != "external-browser":
        return None
    browser = ExternalBrowser(
        cfg.discovery_url, cfg.client_id or "o2c-cli", cfg.scopes, http
    )
    return CachedToken(browser.fetch)


_STRATEGIES: dict[str, Callable[[Config, httpx.Client], Credentials | None]] = {
    # 試す順に並べる
    "token": _token,
    "oauth-m2m": _oauth_m2m,
    "external-browser": _external_browser,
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
