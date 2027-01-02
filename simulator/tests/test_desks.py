import pytest
from o2c import ApiError, Resource

from o2csim.desks import change


def test_change_reads_again_when_the_etag_is_stale() -> None:
    etags = iter(["old", "new"])
    sent: list[tuple[str, str, str]] = []

    def get(name: str) -> Resource[str]:
        return Resource("DRAFT", next(etags))

    def act(name: str, body: str, *, etag: str) -> Resource[str]:
        sent.append((name, body, etag))
        if etag == "old":
            raise ApiError("POST", name, 412, "stale")
        return Resource("CONFIRMED", "newer")

    assert change(get, act, "salesOrders/1", "body") == "CONFIRMED"
    assert sent == [("salesOrders/1", "body", "old"), ("salesOrders/1", "body", "new")]


def test_change_skips_a_finished_transition_and_raises_other_errors() -> None:
    def get(name: str) -> Resource[str]:
        return Resource("CONFIRMED", "1")

    def act(name: str, *, etag: str) -> Resource[str]:
        raise ApiError("POST", name, 409, "conflict")

    assert (
        change(get, act, "salesOrders/1", skip_if=lambda s: s != "DRAFT") == "CONFIRMED"
    )
    with pytest.raises(ApiError, match="409"):
        change(get, act, "salesOrders/1")
