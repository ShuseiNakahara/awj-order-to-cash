"""日本の営業日カレンダー (シミュレーションに十分な精度の近似)。

国民の祝日は、2018年に改正された祝日法に従う (天皇誕生日は2月23日、スポーツの日は10月)。
春分の日と秋分の日は、1980〜2099年に有効な標準の天文計算の近似式で求める。
このほかに会社の休日 (年末年始 12月29日〜1月3日、お盆 8月13日〜16日) を加える。
会社は休業するが、オンラインで注文する得意先と EDI の送信元は休業しない。
"""

from __future__ import annotations

from datetime import date, timedelta
from functools import cache


def _nth_weekday(year: int, month: int, weekday: int, n: int) -> date:
    d = date(year, month, 1)
    d += timedelta(days=(weekday - d.weekday()) % 7)
    return d + timedelta(weeks=n - 1)


def _vernal_equinox(year: int) -> int:
    return int(20.8431 + 0.242194 * (year - 1980) - (year - 1980) // 4)


def _autumnal_equinox(year: int) -> int:
    return int(23.2488 + 0.242194 * (year - 1980) - (year - 1980) // 4)


@cache
def national_holidays(year: int) -> frozenset[date]:
    mon = 0
    days = {
        date(year, 1, 1),
        date(year, 2, 11),
        date(year, 2, 23),
        date(year, 4, 29),
        date(year, 5, 3),
        date(year, 5, 4),
        date(year, 5, 5),
        date(year, 8, 11),
        date(year, 11, 3),
        date(year, 11, 23),
        _nth_weekday(year, 1, mon, 2),  # 成人の日
        _nth_weekday(year, 7, mon, 3),  # 海の日
        _nth_weekday(year, 9, mon, 3),  # 敬老の日
        _nth_weekday(year, 10, mon, 2),  # スポーツの日
        date(year, 3, _vernal_equinox(year)),
        date(year, 9, _autumnal_equinox(year)),
    }
    # 国民の休日: 2 つの祝日に挟まれた平日 (9月に発生する)
    for d in sorted(days):
        mid = d + timedelta(days=1)
        if mid not in days and d + timedelta(days=2) in days and mid.weekday() != 6:
            days.add(mid)
    # 振替休日: 日曜日にあたる祝日は、その後の祝日でない最初の日に振り替える
    for d in sorted(days):
        if d.weekday() == 6:
            sub = d + timedelta(days=1)
            while sub in days:
                sub += timedelta(days=1)
            days.add(sub)
    return frozenset(days)


def is_company_holiday(d: date) -> bool:
    return (
        (d.month == 12 and d.day >= 29)
        or (d.month == 1 and d.day <= 3)
        or (d.month == 8 and 13 <= d.day <= 16)
    )


def is_business_day(d: date) -> bool:
    return (
        d.weekday() < 5
        and d not in national_holidays(d.year)
        and not is_company_holiday(d)
    )


def is_bank_business_day(d: date) -> bool:
    """銀行は土日、国民の祝日、12月31日〜1月3日に休業し、お盆には休業しない。"""
    return (
        d.weekday() < 5
        and d not in national_holidays(d.year)
        and not (d.month == 12 and d.day == 31)
        and not (d.month == 1 and d.day <= 3)
    )


def add_business_days(d: date, n: int) -> date:
    step = 1 if n >= 0 else -1
    remaining = abs(n)
    while remaining:
        d += timedelta(days=step)
        if is_business_day(d):
            remaining -= 1
    return d


def next_business_day(d: date, *, inclusive: bool = True, bank: bool = False) -> date:
    ok = is_bank_business_day if bank else is_business_day
    if not inclusive:
        d += timedelta(days=1)
    while not ok(d):
        d += timedelta(days=1)
    return d


def previous_business_day(
    d: date, *, inclusive: bool = True, bank: bool = False
) -> date:
    ok = is_bank_business_day if bank else is_business_day
    if not inclusive:
        d -= timedelta(days=1)
    while not ok(d):
        d -= timedelta(days=1)
    return d


def nth_business_day(year: int, month: int, n: int) -> date:
    return add_business_days(date(year, month, 1) - timedelta(days=1), n)


def month_end(d: date) -> date:
    nxt = date(d.year + (d.month == 12), d.month % 12 + 1, 1)
    return nxt - timedelta(days=1)
