"""会社と銀行の営業日カレンダー。

国民の祝日、銀行の休業日、営業日の計算は holidays パッケージに任せ、ここでは会社の休日だけを定める
(docs/decisions/0017)。判定できるのは 2099 年まで。
会社は休業するが、オンラインで注文する得意先と EDI の送信元は休業しない。
"""

from __future__ import annotations

from datetime import date, timedelta

from holidays.constants import BANK as BANK_HOLIDAY
from holidays.constants import PUBLIC
from holidays.countries import Japan

# 会社は国民の祝日のほかに、年末年始 (12月29日〜1月3日) とお盆 (8月13日〜16日) に休業する
COMPANY = Japan()
COMPANY.update(
    {
        date(year, month, day): "会社休業日"
        for year in range(Japan.start_year, Japan.end_year + 1)
        for month, first, last in ((1, 1, 3), (8, 13, 16), (12, 29, 31))
        for day in range(first, last + 1)
    }
)
# 銀行は国民の祝日と 12月31日〜1月3日に休業し、お盆には休業しない
BANK = Japan(categories=(PUBLIC, BANK_HOLIDAY))


def month_end(d: date) -> date:
    nxt = date(d.year + (d.month == 12), d.month % 12 + 1, 1)
    return nxt - timedelta(days=1)
