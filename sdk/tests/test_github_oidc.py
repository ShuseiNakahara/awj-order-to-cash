import json
import time
from urllib.parse import parse_qs

import httpx
import pytest

from o2c import AuthenticationError, O2CClient

ISSUER = "http://keycloak/realms/awj"
GITHUB = "https://github.example/token?api-version=2.0"


@pytest.fixture(autouse=True)
def job(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("ACTIONS_ID_TOKEN_REQUEST_URL", GITHUB)
    monkeypatch.setenv("ACTIONS_ID_TOKEN_REQUEST_TOKEN", "job-token")


def client(github_status: int = 200, lost_responses: int = 0) -> O2CClient:
    issued = 0
    used: set[str] = set()

    def respond(request: httpx.Request) -> httpx.Response:
        nonlocal issued
        url = request.url
        if url.host == "github.example":
            assert dict(url.params) == {"api-version": "2.0", "audience": ISSUER}
            assert request.headers["Authorization"] == "Bearer job-token"
            issued += 1
            return httpx.Response(github_status, json={"value": f"id-token-{issued}"})
        if url.path.endswith("openid-configuration"):
            metadata = {"issuer": ISSUER, "token_endpoint": f"{ISSUER}/token"}
            return httpx.Response(200, json=metadata)
        if url.path.endswith("/token"):
            form = parse_qs(request.content.decode())
            assert form["grant_type"] == ["client_credentials"]
            assert "Authorization" not in request.headers
            (assertion,) = form["client_assertion"]
            if assertion in used:
                return httpx.Response(400, text="Token reuse detected")
            used.add(assertion)
            if len(used) <= lost_responses:
                raise httpx.ReadError("lost")
            return httpx.Response(200, json={"access_token": json.dumps(form)})
        return httpx.Response(200, json={"name": request.headers["Authorization"]})

    return O2CClient(
        client_id="ci-verifier",
        discovery_url=f"{ISSUER}/.well-known/openid-configuration",
        http=httpx.Client(transport=httpx.MockTransport(respond)),
    )


def test_each_access_token_needs_a_new_id_token() -> None:
    o2c = client()
    assert "id-token-1" in o2c.sales_orders.get("salesOrders/1").body["name"]
    assert "id-token-1" in o2c.sales_orders.get("salesOrders/1").body["name"]
    renewed = o2c.sales_orders._api._credentials.headers(refresh=True)
    assert "id-token-2" in renewed["Authorization"]


def test_a_lost_token_response_is_retried_with_a_new_id_token(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setattr(time, "sleep", lambda _: None)
    order = client(lost_responses=1).sales_orders.get("salesOrders/1").body
    assert "id-token-2" in order["name"]


def test_a_github_failure_is_an_authentication_error() -> None:
    with pytest.raises(AuthenticationError, match="403"):
        client(github_status=403).sales_orders.get("salesOrders/1")


def test_a_job_without_the_permission_has_no_credentials(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.delenv("ACTIONS_ID_TOKEN_REQUEST_URL")
    with pytest.raises(ValueError, match="cannot configure credentials"):
        client()
