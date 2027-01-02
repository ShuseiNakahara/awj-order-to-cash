import time

import httpx
import pytest

from o2c import ApiError, AuthenticationError, O2CClient


class Server:
    """認可サーバーと API を兼ねる代役。API の応答は順に返す。"""

    def __init__(self, *responses: httpx.Response, expires_in: int = 300) -> None:
        self.responses = list(responses)
        self.expires_in = expires_in
        self.tokens = 0
        self.requests: list[httpx.Request] = []

    def __call__(self, request: httpx.Request) -> httpx.Response:
        if request.url.host == "idp":
            if request.url.path == "/discovery":
                return httpx.Response(200, json={"token_endpoint": "http://idp/token"})
            self.tokens += 1
            return httpx.Response(
                200,
                json={
                    "access_token": f"token-{self.tokens}",
                    "expires_in": self.expires_in,
                },
            )
        self.requests.append(request)
        return self.responses.pop(0)

    def client(self) -> O2CClient:
        return O2CClient(
            api_url="http://api",
            discovery_url="http://idp/discovery",
            client_id="c",
            client_secret="s",
            auth_type="oauth-m2m",
            http=httpx.Client(transport=httpx.MockTransport(self)),
        )

    def sent(self, header: str) -> list[str]:
        return [r.headers[header] for r in self.requests]


@pytest.fixture(autouse=True)
def no_sleep(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(time, "sleep", lambda _: None)


def order() -> httpx.Response:
    return httpx.Response(200, json={"name": "salesOrders/1"}, headers={"ETag": '"1"'})


def test_the_token_is_cached_until_just_before_it_expires() -> None:
    server = Server(order(), order())
    client = server.client()
    assert client.sales_orders.get("salesOrders/1").etag == '"1"'
    client.sales_orders.get("salesOrders/1")
    assert server.tokens == 1

    server = Server(order(), order(), expires_in=20)
    client = server.client()
    client.sales_orders.get("salesOrders/1")
    client.sales_orders.get("salesOrders/1")
    assert server.tokens == 2


def test_a_rejected_token_is_replaced_once() -> None:
    server = Server(httpx.Response(401), order())
    server.client().sales_orders.get("salesOrders/1")
    assert server.sent("Authorization") == ["Bearer token-1", "Bearer token-2"]

    server = Server(httpx.Response(401), httpx.Response(401, text="no"))
    with pytest.raises(ApiError, match="401: no"):
        server.client().sales_orders.get("salesOrders/1")


def test_retries_reuse_the_generated_idempotency_key() -> None:
    server = Server(httpx.Response(503), order())
    server.client().sales_orders.create({"purchaseOrderNumber": None})
    first, second = server.sent("Idempotency-Key")
    assert first == second
    assert server.requests[0].content == b"{}"


def test_problem_details_are_raised_without_a_retry() -> None:
    problem = {"detail": "stale"}
    headers = {"content-type": "application/problem+json"}
    server = Server(httpx.Response(412, json=problem, headers=headers))
    with pytest.raises(ApiError, match="412: stale") as e:
        server.client().sales_orders.confirm("salesOrders/1", etag='"0"')
    assert (e.value.status, e.value.problem) == (412, problem)


def test_list_follows_the_page_tokens() -> None:
    server = Server(
        httpx.Response(200, json={"openItems": [{"n": 1}], "nextPageToken": "p2"}),
        httpx.Response(200, json={"openItems": [{"n": 2}]}),
    )
    items = server.client().open_items.list(filter="f", as_of="2025-04-01")
    assert [dict(i) for i in items] == [{"n": 1}, {"n": 2}]
    assert server.requests[1].url.params["pageToken"] == "p2"
    assert server.requests[1].url.params["filter"] == "f"


def test_a_replayed_creation_has_a_body_but_no_etag() -> None:
    replay = httpx.Response(201, json={"name": "salesOrders/1"})
    created = Server(replay).client().sales_orders.create({}, idempotency_key="k")
    assert created.body["name"] == "salesOrders/1"
    with pytest.raises(ValueError, match="no ETag"):
        _ = created.etag


@pytest.mark.parametrize("error", [httpx.ReadError, httpx.ConnectTimeout])
def test_a_lost_connection_is_retried(error: type[httpx.TransportError]) -> None:
    attempts = 0

    def respond(request: httpx.Request) -> httpx.Response:
        nonlocal attempts
        attempts += 1
        if attempts == 1:
            raise error("lost")
        return order()

    http = httpx.Client(transport=httpx.MockTransport(respond))
    client = O2CClient(token="t", auth_type="token", http=http)
    assert client.sales_orders.get("salesOrders/1").body["name"] == "salesOrders/1"


def test_a_missing_realm_is_not_an_api_error() -> None:
    missing = httpx.MockTransport(lambda _: httpx.Response(404, text="no realm"))
    http = httpx.Client(transport=missing)
    client = O2CClient(
        client_id="c", client_secret="s", auth_type="oauth-m2m", http=http
    )
    with pytest.raises(AuthenticationError, match="404: no realm"):
        client.sales_orders.get("salesOrders/1")
