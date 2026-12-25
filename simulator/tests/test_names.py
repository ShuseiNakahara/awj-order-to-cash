import random
import unicodedata

from o2csim import names


def test_bank_kana_is_half_width_upper_case_and_nfkc_round_trips() -> None:
    assert names.to_bank_kana("ジテンシャ・ショップ") == "ｼﾞﾃﾝｼﾔ.ｼﾖﾂﾌﾟ"
    hw = names.payer_name("株式会社", True, "サイクル")
    assert hw == "ｶ)ｻｲｸﾙ"
    assert unicodedata.normalize("NFKC", hw) == "カ)サイクル"


def test_corporate_numbers_carry_a_valid_check_digit() -> None:
    rng = random.Random(7)
    for _ in range(200):
        n = names.corporate_number(rng)
        base = n[1:]
        total = sum(
            int(p) * (1 if i % 2 == 0 else 2) for i, p in enumerate(reversed(base))
        )
        assert len(n) == 13 and int(n[0]) == 9 - total % 9


def test_jan_check_digit() -> None:
    assert (
        names.jan_code("4901234", 56789) == "4901234567894"
    )  # textbook GTIN-13 example


def test_generation_is_deterministic_for_a_seed() -> None:
    a = [names.company(random.Random(3), "SPECIALTY_DEALER") for _ in range(5)]
    b = [names.company(random.Random(3), "SPECIALTY_DEALER") for _ in range(5)]
    assert a == b


def test_every_product_payload_uses_adventureworks_codes() -> None:
    from o2csim import catalog

    products = [
        p
        for f in catalog.BASE_FAMILIES + catalog.LAUNCH_POOL
        for p in catalog.expand(f)
    ]
    assert {p["productLine"] for p in products} == {"R", "M", "T", "S", None}
    assert {p["class"] for p in products} == {"H", "M", "L", None}
    assert {p["style"] for p in products} == {"W", "M", "U", None}
    assert len({p["productNumber"] for p in products}) == len(products)


def test_payer_stem_ignores_legal_form() -> None:
    assert (
        names.payer_stem("ｶ)ｼﾅﾉｽﾎﾟｰﾂ")
        == names.payer_stem("ｼﾅﾉｽﾎﾟｰﾂ(ｶ")
        == names.payer_stem("ｼﾅﾉｽﾎﾟｰﾂ")
        == "ｼﾅﾉｽﾎﾟｰﾂ"
    )
    assert names.payer_stem("ｶ)ｼﾅﾉｽﾎﾟｰﾂ") != names.payer_stem("ｶ)ｼﾅﾉｻｲｸﾙ")
