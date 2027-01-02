from datetime import date

from o2csim.jpcal import BANK, COMPANY


def test_company_holidays_close_the_business_but_not_the_bank() -> None:
    for d in (date(2025, 8, 13), date(2026, 8, 14), date(2025, 12, 29)):
        assert not COMPANY.is_working_day(d)
        assert BANK.is_working_day(d)


def test_bank_closes_on_new_years_eve() -> None:
    assert BANK.is_working_day(date(2025, 12, 30))
    assert not BANK.is_working_day(date(2025, 12, 31))


def test_company_calendar_skips_national_and_company_holidays() -> None:
    # 振替休日 (5月6日) を含むゴールデンウィークをまたぐ
    assert COMPANY.get_nth_working_day(date(2025, 5, 2), 1) == date(2025, 5, 7)
    # 国民の休日 (9月22日) を含む連休をまたぐ
    assert COMPANY.get_nth_working_day(date(2026, 9, 18), 1) == date(2026, 9, 24)
    # 1月1日〜3日は休業、1月4日は日曜日
    assert COMPANY.get_nth_working_day(date(2025, 12, 31), 3) == date(2026, 1, 7)
