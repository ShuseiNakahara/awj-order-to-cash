"""SDK の全メソッドの要求が、API の契約 (api/openapi.yaml) と一致することを確認する。"""

import inspect
import re
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any

import httpx
import pytest
import yaml

from o2c import O2CClient

CONTRACT = yaml.safe_load(
    (Path(__file__).parents[2] / "api" / "openapi.yaml").read_text(encoding="utf-8")
)
ARGUMENTS = {
    "price_list": "priceLists/PL-1",
    "customer_id": "X-1",
    "product_id": "X-1",
    "special_offer_id": "X-1",
    "body": {"key": "value"},
    "patch": {"key": "value"},
    "etag": '"1"',
    "filter": 'state = "OPEN"',
    "as_of": "2025-04-01",
    # idempotency_key は省略し、SDK がキーを生成することも確認する
}
SERVICES = {
    name: service
    for name, service in vars(
        O2CClient(token="t", api_url="http://api", auth_type="token")
    ).items()
    if type(service).__module__ == "o2c.services"
}
METHODS = [
    (service, method)
    for service, instance in SERVICES.items()
    for method, _ in inspect.getmembers(instance, inspect.ismethod)
    if not method.startswith("_")
]


def call(service: str, method: str) -> httpx.Request:
    sent: list[httpx.Request] = []

    def respond(request: httpx.Request) -> httpx.Response:
        sent.append(request)
        collection = request.url.path.lstrip("/")
        return httpx.Response(200, json={collection: []}, headers={"ETag": '"2"'})

    client = O2CClient(
        token="t",
        api_url="http://api",
        auth_type="token",
        http=httpx.Client(transport=httpx.MockTransport(respond)),
    )
    function: Callable[..., object] = getattr(getattr(client, service), method)
    first, *rest = service.split("_")
    name = f"{first}{''.join(word.title() for word in rest)}/X-1"
    arguments = {"name": name, **ARGUMENTS}
    result = function(
        **{
            p: arguments[p]
            for p in inspect.signature(function).parameters
            if p in arguments
        }
    )
    if isinstance(result, Iterator):
        list(result)
    (request,) = sent
    return request


def operation(request: httpx.Request) -> dict[str, Any]:
    for template, item in CONTRACT["paths"].items():
        pattern = re.sub(r"\\{\w+\\}", "[^/:]+", re.escape(template))
        if re.fullmatch(pattern, request.url.path):
            found = item.get(request.method.lower())
            if found:
                return found
    raise AssertionError(f"not in the contract: {request.method} {request.url.path}")


def resolve(node: dict[str, Any]) -> dict[str, Any]:
    if "$ref" not in node:
        return node
    target = CONTRACT
    for key in node["$ref"].removeprefix("#/").split("/"):
        target = target[key]
    return target


@pytest.mark.parametrize(("service", "method"), METHODS)
def test_request_matches_the_contract(service: str, method: str) -> None:
    request = call(service, method)
    contract = operation(request)
    parameters = [resolve(p) for p in contract.get("parameters", [])]
    query = {
        p["name"]: p.get("required", False) for p in parameters if p["in"] == "query"
    }
    headers = {p["name"].lower() for p in parameters if p["in"] == "header"}

    assert set(request.url.params) <= set(query)
    assert {name for name, required in query.items() if required} <= set(
        request.url.params
    )
    assert headers == {"if-match", "idempotency-key"} & set(request.headers)
    if "requestBody" in contract:
        assert (
            request.headers["Content-Type"]
            in resolve(contract["requestBody"])["content"]
        )
    else:
        assert not request.content
