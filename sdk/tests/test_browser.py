import base64
import hashlib
import stat
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

import httpx
import pytest

from o2c import AuthenticationError, O2CClient
from o2c import browser as login

ISSUER = "http://keycloak"


class Keycloak:
    """認可コードと PKCE を検証する Keycloak と、利用者のブラウザの代役。"""

    def __init__(self) -> None:
        self.logins: list[dict[str, str]] = []
        self.session_active = True
        self.denied = False

    def open(self, url: str) -> bool:
        query = {k: v[0] for k, v in parse_qs(urlsplit(url).query).items()}
        self.logins.append(query)
        callback = query["redirect_uri"]
        forged = httpx.get(callback, params={"code": "stolen", "state": "forged"})
        assert forged.status_code == 404
        result = {"error": "access_denied"} if self.denied else {"code": "code-1"}
        httpx.get(callback, params={**result, "state": query["state"]})
        return True

    def respond(self, request: httpx.Request) -> httpx.Response:
        if request.url.path.endswith("openid-configuration"):
            endpoints = {
                "authorization_endpoint": f"{ISSUER}/auth",
                "token_endpoint": f"{ISSUER}/token",
            }
            return httpx.Response(200, json=endpoints)
        if request.url.path != "/token":
            name = request.headers["Authorization"]
            return httpx.Response(200, json={"name": name})
        form = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
        assert form["client_id"] == "o2c-cli"
        if form["grant_type"] == "authorization_code":
            digest = hashlib.sha256(form["code_verifier"].encode()).digest()
            challenge = base64.urlsafe_b64encode(digest).rstrip(b"=").decode()
            assert form["code"] == "code-1"
            assert challenge == self.logins[-1]["code_challenge"]
            assert form["redirect_uri"] == self.logins[-1]["redirect_uri"]
            self.session_active = True
        elif not self.session_active:
            return httpx.Response(400, json={"error": "invalid_grant"})
        else:
            assert form["refresh_token"] == "refresh-1"
        grant = {"access_token": form["grant_type"], "refresh_token": "refresh-1"}
        return httpx.Response(200, json=grant)

    def call(self, scopes: str | None = None) -> str:
        """新しいプロセスに相当する、メモリにトークンがないクライアントで API を呼び出す。"""
        client = O2CClient(
            discovery_url=f"{ISSUER}/.well-known/openid-configuration",
            auth_type="external-browser",
            scopes=scopes,
            http=httpx.Client(transport=httpx.MockTransport(self.respond)),
        )
        return client.sales_orders.get("salesOrders/1").body["name"]


@pytest.fixture
def keycloak(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> Keycloak:
    fake = Keycloak()
    monkeypatch.setenv("HOME", str(tmp_path))
    monkeypatch.setattr(login.webbrowser, "open", fake.open)
    return fake


def test_the_login_is_reused_until_the_session_ends(
    keycloak: Keycloak, tmp_path: Path
) -> None:
    assert keycloak.call() == "Bearer authorization_code"
    assert keycloak.call() == "Bearer refresh_token"
    assert len(keycloak.logins) == 1
    keycloak.session_active = False
    assert keycloak.call() == "Bearer authorization_code"

    (saved,) = (tmp_path / ".o2c").iterdir()
    assert stat.S_IMODE(saved.stat().st_mode) == 0o600
    assert stat.S_IMODE(saved.parent.stat().st_mode) == 0o700


def test_other_scopes_need_another_login(keycloak: Keycloak) -> None:
    keycloak.call()
    assert "scope" not in keycloak.logins[0]
    keycloak.call(scopes="orders.write credit.approve")
    assert keycloak.logins[1]["scope"] == "orders.write credit.approve"


def test_a_denied_or_abandoned_login_is_an_authentication_error(
    keycloak: Keycloak, monkeypatch: pytest.MonkeyPatch
) -> None:
    keycloak.denied = True
    with pytest.raises(AuthenticationError, match="access_denied"):
        keycloak.call()
    monkeypatch.setattr(login.webbrowser, "open", lambda _: False)
    monkeypatch.setattr(login, "LOGIN_TIMEOUT", 0.01)
    with pytest.raises(AuthenticationError, match="no login within"):
        keycloak.call()
