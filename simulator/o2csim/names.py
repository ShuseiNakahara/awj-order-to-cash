"""Fictional Japanese business names, bank payer names (振込名義) and check digits.

Every name is generated from generic parts; any resemblance to a real
company is accidental. Codes such as corporate numbers and JAN codes carry
valid check digits so that data-quality checks downstream have something real
to verify, but they are not registered to anyone.
"""

from __future__ import annotations

import random
import re
import unicodedata

# (code, prefecture, capital/major city). Territories come from the API.
PREFECTURES = [
    ("01", "北海道", "札幌市中央区"),
    ("02", "青森県", "青森市"),
    ("03", "岩手県", "盛岡市"),
    ("04", "宮城県", "仙台市青葉区"),
    ("05", "秋田県", "秋田市"),
    ("06", "山形県", "山形市"),
    ("07", "福島県", "郡山市"),
    ("08", "茨城県", "水戸市"),
    ("09", "栃木県", "宇都宮市"),
    ("10", "群馬県", "高崎市"),
    ("11", "埼玉県", "さいたま市大宮区"),
    ("12", "千葉県", "千葉市中央区"),
    ("13", "東京都", "世田谷区"),
    ("14", "神奈川県", "横浜市港北区"),
    ("15", "新潟県", "新潟市中央区"),
    ("16", "富山県", "富山市"),
    ("17", "石川県", "金沢市"),
    ("18", "福井県", "福井市"),
    ("19", "山梨県", "甲府市"),
    ("20", "長野県", "松本市"),
    ("21", "岐阜県", "岐阜市"),
    ("22", "静岡県", "浜松市中央区"),
    ("23", "愛知県", "名古屋市中区"),
    ("24", "三重県", "四日市市"),
    ("25", "滋賀県", "大津市"),
    ("26", "京都府", "京都市下京区"),
    ("27", "大阪府", "大阪市北区"),
    ("28", "兵庫県", "神戸市中央区"),
    ("29", "奈良県", "奈良市"),
    ("30", "和歌山県", "和歌山市"),
    ("31", "鳥取県", "鳥取市"),
    ("32", "島根県", "松江市"),
    ("33", "岡山県", "岡山市北区"),
    ("34", "広島県", "広島市中区"),
    ("35", "山口県", "下関市"),
    ("36", "徳島県", "徳島市"),
    ("37", "香川県", "高松市"),
    ("38", "愛媛県", "松山市"),
    ("39", "高知県", "高知市"),
    ("40", "福岡県", "福岡市博多区"),
    ("41", "佐賀県", "佐賀市"),
    ("42", "長崎県", "長崎市"),
    ("43", "熊本県", "熊本市中央区"),
    ("44", "大分県", "大分市"),
    ("45", "宮崎県", "宮崎市"),
    ("46", "鹿児島県", "鹿児島市"),
    ("47", "沖縄県", "那覇市"),
]
# Rough share of bicycle retail by prefecture group: population-weighted, Kanto/Kansai heavy.
PREFECTURE_WEIGHT = {
    "11": 6,
    "12": 5,
    "13": 12,
    "14": 8,
    "23": 6,
    "27": 8,
    "28": 4,
    "40": 4,
    "01": 4,
    "04": 2,
    "22": 3,
    "26": 2,
    "34": 2,
    "08": 2,
    "09": 1.5,
    "10": 1.5,
    "15": 1.5,
    "20": 1.5,
    "21": 1.5,
}

PLACES = [
    ("北斗", "ホクト"),
    ("青葉", "アオバ"),
    ("緑ヶ丘", "ミドリガオカ"),
    ("桜台", "サクラダイ"),
    ("湊", "ミナト"),
    ("東雲", "シノノメ"),
    ("若葉", "ワカバ"),
    ("朝日", "アサヒ"),
    ("中央", "チユウオウ"),
    ("城南", "ジヨウナン"),
    ("城北", "ジヨウホク"),
    ("湘南", "シヨウナン"),
    ("武蔵野", "ムサシノ"),
    ("浪速", "ナニワ"),
    ("瀬戸", "セト"),
    ("出雲", "イズモ"),
    ("筑紫", "ツクシ"),
    ("吉備", "キビ"),
    ("三河", "ミカワ"),
    ("信濃", "シナノ"),
    ("飛騨", "ヒダ"),
    ("房総", "ボウソウ"),
    ("常盤", "トキワ"),
    ("みなみ", "ミナミ"),
    ("ひかり", "ヒカリ"),
]
SURNAMES = [
    ("佐々木", "ササキ"),
    ("山口", "ヤマグチ"),
    ("松本", "マツモト"),
    ("井上", "イノウエ"),
    ("木村", "キムラ"),
    ("林", "ハヤシ"),
    ("清水", "シミズ"),
    ("山崎", "ヤマザキ"),
    ("森", "モリ"),
    ("池田", "イケダ"),
    ("橋本", "ハシモト"),
    ("阿部", "アベ"),
    ("石川", "イシカワ"),
    ("前田", "マエダ"),
    ("藤田", "フジタ"),
    ("小川", "オガワ"),
    ("岡田", "オカダ"),
    ("後藤", "ゴトウ"),
    ("長谷川", "ハセガワ"),
    ("村上", "ムラカミ"),
    ("近藤", "コンドウ"),
    ("石井", "イシイ"),
    ("坂本", "サカモト"),
    ("遠藤", "エンドウ"),
    ("青木", "アオキ"),
    ("藤井", "フジイ"),
    ("西村", "ニシムラ"),
    ("福田", "フクダ"),
    ("太田", "オオタ"),
    ("三浦", "ミウラ"),
]
COINED = [
    ("アルテ", "アルテ"),
    ("ミルフィ", "ミルフイ"),
    ("ソレイユ", "ソレイユ"),
    ("ハルカ", "ハルカ"),
    ("ノヴァ", "ノバ"),
    ("リーフ", "リーフ"),
    ("ベルデ", "ベルデ"),
    ("クオーレ", "クオーレ"),
    ("ステラ", "ステラ"),
    ("フォレスタ", "フオレスタ"),
]

DEALER_SUFFIX = [
    ("サイクル", "サイクル"),
    ("輪業", "リンギヨウ"),
    ("自転車店", "ジテンシヤテン"),
    ("サイクルショップ", "サイクルシヨツプ"),
    ("モータース", "モータース"),
    ("商会", "シヨウカイ"),
    ("スポーツ", "スポーツ"),
    ("サイクルワークス", "サイクルワークス"),
]
MASS_SUFFIX = [
    ("ホームセンター", "ホームセンター"),
    ("マート", "マート"),
    ("ストアーズ", "ストアーズ"),
    ("スポーツデポ", "スポーツデポ"),
]
EC_SUFFIX = [
    ("コマース", "コマース"),
    ("オンライン", "オンライン"),
    ("ネットサイクル", "ネツトサイクル"),
    ("デジタル", "デジタル"),
]
CORP_SUFFIX = [
    ("シェアサイクル", "シエアサイクル"),
    ("ロジスティクス", "ロジステイクス"),
    ("交通", "コウツウ"),
    ("警備保障", "ケイビホシヨウ"),
    ("郵便配送", "ユウビンハイソウ"),
    ("リース", "リース"),
]
# (name, country, state, city): only states present in person.state_province
OVERSEAS = [
    ("Pacific Cycle Distribution Inc.", "US", "CA", "Oakland"),
    ("Cascade Velo Imports LLC", "US", "WA", "Tacoma"),
    ("Southern Cross Cycles Pty Ltd", "AU", "NSW", "Parramatta"),
    ("Harbour Bikes Trading Pty Ltd", "AU", "NSW", "Newcastle"),
    ("Taipei Ride Imports Co., Ltd.", "TW", "TPE", "Taipei"),
    ("Golden Gate Bicycle Supply Inc.", "US", "CA", "San Jose"),
    ("Formosa Velo Trading Co., Ltd.", "TW", "TPE", "Taipei"),
    ("Evergreen Wheel Distributors LLC", "US", "WA", "Spokane"),
]

LEGAL_FORMS = {  # name prefix/suffix, payer-name abbreviation as banks print it
    "株式会社": "ｶ",
    "有限会社": "ﾕ",
    "合同会社": "ﾄﾞ",
}

# --------------------------------------------------------------- kana handling


def _build_halfwidth_map() -> dict[str, str]:
    out: dict[str, str] = {}
    bases = [chr(c) for c in range(0xFF66, 0xFF9E)]
    for b in bases:
        for mark in ("", "\uff9e", "\uff9f"):
            full = unicodedata.normalize("NFKC", b + mark)
            if len(full) == 1 and full not in out:
                out[full] = b + mark
    out["ー"] = "ｰ"
    out["・"] = "."  # banks use a full stop for the middle dot
    out["\u3000"] = " "
    return out


_HW = _build_halfwidth_map()
_SMALL_TO_LARGE = str.maketrans("ァィゥェォッャュョヮヵヶ", "アイウエオツヤユヨワカケ")


def to_bank_kana(text: str) -> str:
    """Katakana → half-width upper-case kana as printed on Zengin bank statements."""
    text = "".join(chr(ord(c) + 0x60) if "ぁ" <= c <= "ゖ" else c for c in text)
    text = text.translate(_SMALL_TO_LARGE)
    return "".join(_HW.get(c, c.upper() if c.isascii() else c) for c in text)


def payer_name(legal_form: str | None, prefix: bool, kana: str) -> str:
    """振込名義: 株式会社〇〇 → ｶ)ﾏﾙﾏﾙ, 〇〇株式会社 → ﾏﾙﾏﾙ(ｶ."""
    body = to_bank_kana(kana)
    if legal_form is None:
        return body
    abbr = LEGAL_FORMS[legal_form]
    return f"{abbr}){body}" if prefix else f"{body}({abbr}"


def payer_stem(payer: str) -> str:
    """What is left of a 振込名義 without the legal form, as far as truncated names (12 characters) keep it."""
    return re.sub(r"^[^()]*\)|\([^()]*$", "", payer)[:10]


# --------------------------------------------------------------- check digits


def corporate_number(rng: random.Random) -> str:
    """法人番号: 12 digits plus a leading check digit (国税庁 specification)."""
    base = "".join(rng.choice("0123456789") for _ in range(12))
    total = sum(int(p) * (1 if i % 2 == 0 else 2) for i, p in enumerate(reversed(base)))
    return str(9 - total % 9) + base


def jan_code(company_prefix: str, item: int) -> str:
    body = f"{company_prefix}{item:05d}"[:12].ljust(12, "0")
    total = sum(int(c) * (3 if i % 2 else 1) for i, c in enumerate(body))
    return body + str((10 - total % 10) % 10)


# --------------------------------------------------------------- generators


def company(rng: random.Random, segment: str) -> tuple[str, str, str]:
    """Returns (name, name_kana in half-width, payer name)."""
    if segment == "OVERSEAS_DISTRIBUTOR":
        name = rng.choice(OVERSEAS)[0]
        return name, "", name.upper().replace(",", "").replace(".", "")
    if segment == "SPECIALTY_DEALER":
        stem = rng.choice(SURNAMES + PLACES)
        suffix = rng.choice(DEALER_SUFFIX)
        form = rng.choices(["株式会社", "有限会社", None], weights=[45, 35, 20])[0]
    elif segment == "MASS_RETAILER":
        stem, suffix, form = (
            rng.choice(COINED + PLACES),
            rng.choice(MASS_SUFFIX),
            "株式会社",
        )
    elif segment == "ECOMMERCE":
        stem, suffix = rng.choice(COINED), rng.choice(EC_SUFFIX)
        form = rng.choice(["株式会社", "合同会社"])
    else:
        stem, suffix, form = rng.choice(PLACES), rng.choice(CORP_SUFFIX), "株式会社"
    core, core_kana = stem[0] + suffix[0], stem[1] + suffix[1]
    prefix = rng.random() < 0.6
    if form is None:
        name = core
    else:
        name = form + core if prefix else core + form
    return name, to_bank_kana(core_kana), payer_name(form, prefix, core_kana)


def weighted_prefecture(rng: random.Random) -> tuple[str, str, str]:
    weights = [PREFECTURE_WEIGHT.get(p[0], 0.7) for p in PREFECTURES]
    return rng.choices(PREFECTURES, weights=weights)[0]


def address(rng: random.Random) -> str:
    return f"{rng.choice(PLACES)[0]}町{rng.randint(1, 9)}-{rng.randint(1, 30)}-{rng.randint(1, 20)}"


def postal_code(rng: random.Random, pref_code: str) -> str:
    return f"{(int(pref_code) * 19) % 990 + 10:03d}-{rng.randint(0, 9999):04d}"
