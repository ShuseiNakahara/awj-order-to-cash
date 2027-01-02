"""日時と金額を、API の形式に変換する。"""

from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
from decimal import Decimal

from o2c.types import Money

JST = timezone(timedelta(hours=9))
D = Decimal


def at(d: date, hh: int, mm: int = 0) -> str:
    return f"{d.isoformat()}T{hh:02d}:{mm:02d}"


def ts(d: date, hh: int, mm: int, ss: int = 0) -> str:
    return datetime(d.year, d.month, d.day, hh, mm, ss, tzinfo=JST).isoformat()


def money(x: Decimal, currency: str) -> Money:
    q = x.quantize(D("1") if currency == "JPY" else D("0.01"))
    units = int(q)
    return {
        "currencyCode": currency,
        "units": str(units),
        "nanos": int((q - units).scaleb(9)),
    }


def amount_of(m: Money) -> Decimal:
    return D(m["units"]) + D(m["nanos"]).scaleb(-9)
