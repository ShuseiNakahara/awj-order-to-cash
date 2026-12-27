from datetime import date
from decimal import Decimal as D

from o2csim.engine import Applications, exact_match
from o2csim.model import OpenItem


def item(number: str, amount: str) -> OpenItem:
    return {
        "invoiceNumber": number,
        "invoiceType": "INVOICE",
        "dueDate": "2025-05-31",
        "openAmount": amount,
    }


def lines(apps: Applications) -> list[tuple[str | None, str, str]]:
    return [
        (x.get("invoiceNumber"), x["applicationType"], x["appliedAmount"])
        for x in apps.lines
    ]


INVOICES = [item("A", "10000"), item("B", "50000")]


def test_exact_match_allows_a_bank_fee_and_credit_memos() -> None:
    assert exact_match(INVOICES, D(0), D(49340), D(1000)) == (
        [INVOICES[1]],
        D(0),
        D(660),
    )
    assert exact_match(INVOICES, D(3000), D(57000), D(1000)) == (
        INVOICES,
        D(3000),
        D(0),
    )
    assert exact_match(INVOICES, D(0), D(30000), D(1000)) is None


def test_the_bank_fee_comes_off_the_last_invoice() -> None:
    apps = Applications("JPY", date(2025, 6, 2))
    apps.settle_exactly(INVOICES, D(660))
    apps.use_credit_memos([item("CM", "-3000")], D(3000))
    assert lines(apps) == [
        ("A", "INVOICE", "10000"),
        ("B", "INVOICE", "49340"),
        ("B", "BANK_FEE", "660"),
        ("CM", "CREDIT_MEMO", "3000"),
    ]


def test_partial_payment_settles_the_oldest_first() -> None:
    apps = Applications("JPY", date(2025, 6, 2))
    assert apps.settle_oldest_first(INVOICES, D(55000), D(1000), chronic=True) == 0
    assert lines(apps) == [
        ("A", "INVOICE", "10000"),
        ("B", "INVOICE", "45000"),
        ("B", "WRITE_OFF", "5000"),
    ]
    apps = Applications("JPY", date(2025, 6, 2))
    assert apps.settle_oldest_first(INVOICES, D(65000), D(1000), chronic=False) == 5000
