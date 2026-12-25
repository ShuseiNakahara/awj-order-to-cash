from datetime import date

from o2csim import jpcal


def test_2025_national_holidays_match_the_cabinet_office_list() -> None:
    expected = {
        date(2025, m, d)
        for m, d in [
            (1, 1),
            (1, 13),
            (2, 11),
            (2, 23),
            (2, 24),
            (3, 20),
            (4, 29),
            (5, 3),
            (5, 4),
            (5, 5),
            (5, 6),
            (7, 21),
            (8, 11),
            (9, 15),
            (9, 23),
            (10, 13),
            (11, 3),
            (11, 23),
            (11, 24),
        ]
    }
    assert jpcal.national_holidays(2025) == expected


def test_2026_silver_week_creates_a_citizens_holiday() -> None:
    h = jpcal.national_holidays(2026)
    assert {date(2026, 9, 21), date(2026, 9, 22), date(2026, 9, 23)} <= h


def test_company_holidays_close_the_business_but_not_the_bank_in_obon() -> None:
    assert not jpcal.is_business_day(date(2025, 8, 14))
    assert jpcal.is_bank_business_day(date(2025, 8, 14))
    assert not jpcal.is_bank_business_day(date(2025, 12, 31))
    assert jpcal.is_bank_business_day(date(2025, 12, 30))


def test_business_day_arithmetic() -> None:
    assert jpcal.add_business_days(date(2025, 4, 25), 1) == date(
        2025, 4, 28
    )  # Fri → Mon
    assert jpcal.add_business_days(date(2025, 5, 2), 1) == date(
        2025, 5, 7
    )  # through Golden Week
    assert jpcal.nth_business_day(2026, 1, 3) == date(
        2026, 1, 7
    )  # 1/1-3 closed, 1/4 Sun
    assert jpcal.previous_business_day(date(2025, 11, 30), bank=True) == date(
        2025, 11, 28
    )
