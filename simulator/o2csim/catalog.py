"""Product catalog in the style of AdventureWorks (MIT; see NOTICE.md).

A family is a product model; its colours × sizes are expanded into products. Prices are in
JPY. Nutrition products carry the reduced tax rate (軽減税率 8%), which
exercises per-rate tax summaries on invoices.
"""

from __future__ import annotations

import random
from collections.abc import Sequence
from dataclasses import dataclass
from typing import Any

COLOR_JA = {
    "Red": "レッド",
    "Black": "ブラック",
    "Silver": "シルバー",
    "Yellow": "イエロー",
    "Blue": "ブルー",
    "White": "ホワイト",
    "Multi": "マルチ",
    "Grey": "グレー",
}
COLOR_CODE = {
    "Red": "R",
    "Black": "B",
    "Silver": "S",
    "Yellow": "Y",
    "Blue": "U",
    "White": "W",
    "Multi": "M",
    "Grey": "G",
}
JA = {"Road": "ロード", "Mountain": "マウンテン", "Touring": "ツーリング"}


@dataclass(frozen=True)
class Family:
    code: str  # SKU stem, e.g. BK-R150
    name_en: str  # e.g. Road-150
    name_ja: str
    subcategory: str
    product_line: (
        str | None
    )  # AdventureWorks codes: R(oad), M(ountain), T(ouring), S(tandard)
    list_price: int
    colors: tuple[str, ...] = ()
    sizes: tuple[str, ...] = ()
    uom: str = "EA"
    tax: str = "STANDARD"
    weight_kg: float | None = None
    demand: float = 1.0  # relative unit demand per SKU
    cls: str | None = None  # H(igh), M(edium), L(ow)
    style: str | None = None  # W(omens), M(ens), U(niversal)


def _bike(
    kind: str,
    num: int,
    price: int,
    colors: Sequence[str],
    sizes: Sequence[str],
    demand: float,
    women: bool = False,
) -> Family:
    letter = kind[0]
    suffix = "-W" if women else ""
    return Family(
        f"BK-{letter}{num}{'W' if women else ''}",
        f"{kind}-{num}{suffix}",
        f"{JA[kind]} {num}{' ウィメンズ' if women else ''}",
        f"{kind.upper()}_BIKES",
        letter,
        price,
        tuple(colors),
        tuple(sizes),
        weight_kg={"Road": 8.2, "Mountain": 12.5, "Touring": 13.4}[kind],
        demand=demand,
        cls="H" if price >= 220000 else "M" if price >= 120000 else "L",
        style="W" if women else "U",
    )


BASE_FAMILIES: list[Family] = [
    _bike("Road", 150, 398000, ["Red", "Black"], ["48", "52", "56", "58"], 0.25),
    _bike("Road", 250, 298000, ["Red", "Black"], ["48", "52", "56", "58"], 0.4),
    _bike("Road", 350, 248000, ["Yellow"], ["44", "48", "52"], 0.3, women=True),
    _bike("Road", 450, 168000, ["Red", "Blue"], ["48", "52", "56"], 0.6),
    _bike("Road", 650, 98000, ["Red", "Black", "White"], ["48", "52", "56", "60"], 1.0),
    _bike("Road", 750, 78000, ["Black", "Silver"], ["48", "52", "56"], 1.2),
    _bike("Mountain", 100, 368000, ["Silver", "Black"], ["38", "42", "46"], 0.2),
    _bike("Mountain", 200, 268000, ["Silver", "Black"], ["38", "42", "46"], 0.35),
    _bike("Mountain", 300, 158000, ["Black"], ["38", "42", "44", "48"], 0.6),
    _bike("Mountain", 400, 128000, ["Silver"], ["38", "40", "42"], 0.5, women=True),
    _bike("Mountain", 500, 88000, ["Silver", "Black"], ["40", "42", "44", "48"], 1.0),
    _bike("Touring", 1000, 238000, ["Blue", "Yellow"], ["46", "50", "54"], 0.3),
    _bike("Touring", 2000, 158000, ["Blue"], ["46", "50", "54"], 0.4),
    _bike("Touring", 3000, 108000, ["Blue", "Yellow"], ["44", "50", "54"], 0.7),
]


def _part(
    code: str,
    en: str,
    ja: str,
    sub: str,
    price: int,
    line: str | None = None,
    colors: Sequence[str] = (),
    sizes: Sequence[str] = (),
    demand: float = 1.0,
    uom: str = "EA",
    tax: str = "STANDARD",
) -> Family:
    cls = en[0] if en[:3] in ("HL ", "ML ", "LL ") else None
    style = (
        "M"
        if en.startswith("Men's")
        else "W"
        if en.startswith("Women's")
        else "U"
        if sizes and colors
        else None
    )
    return Family(
        code,
        en,
        ja,
        sub,
        line[0] if line is not None else "S" if colors else None,
        price,
        tuple(colors),
        tuple(sizes),
        uom,
        tax,
        None,
        demand,
        cls,
        style,
    )


BASE_FAMILIES += [
    _part(
        "HB-R956",
        "HL Road Handlebars",
        "HL ロードハンドルバー",
        "HANDLEBARS",
        18800,
        "ROAD",
        demand=0.8,
    ),
    _part(
        "HB-M243",
        "LL Mountain Handlebars",
        "LL MTBハンドルバー",
        "HANDLEBARS",
        6800,
        "MOUNTAIN",
        demand=1.5,
    ),
    _part(
        "BB-7421",
        "LL Bottom Bracket",
        "LL ボトムブラケット",
        "BOTTOM_BRACKETS",
        4800,
        demand=1.2,
    ),
    _part(
        "BB-9108",
        "HL Bottom Bracket",
        "HL ボトムブラケット",
        "BOTTOM_BRACKETS",
        12800,
        demand=0.6,
    ),
    _part("BK-R64Y", "Rear Brakes", "リアブレーキ", "BRAKES", 9800, demand=1.5),
    _part("FB-9873", "Front Brakes", "フロントブレーキ", "BRAKES", 9800, demand=1.5),
    _part("CH-0234", "Chain", "チェーン", "CHAINS", 3800, demand=4),
    _part(
        "CS-4759", "LL Crankset", "LL クランクセット", "CRANKSETS", 16800, demand=0.8
    ),
    _part(
        "CS-9183", "HL Crankset", "HL クランクセット", "CRANKSETS", 42800, demand=0.3
    ),
    _part(
        "RD-2308",
        "Rear Derailleur",
        "リアディレイラー",
        "DERAILLEURS",
        12800,
        demand=1.2,
    ),
    _part(
        "FD-2342",
        "Front Derailleur",
        "フロントディレイラー",
        "DERAILLEURS",
        9800,
        demand=1.0,
    ),
    _part("FK-5136", "ML Fork", "ML フォーク", "FORKS", 22800, demand=0.4),
    _part("HS-0296", "ML Headset", "ML ヘッドセット", "HEADSETS", 6800, demand=0.6),
    _part(
        "FR-M94S",
        "HL Mountain Frame",
        "HL MTBフレーム",
        "MOUNTAIN_FRAMES",
        128000,
        "MOUNTAIN",
        ["Silver", "Black"],
        ["42", "46"],
        0.15,
    ),
    _part(
        "FR-R92R",
        "HL Road Frame",
        "HL ロードフレーム",
        "ROAD_FRAMES",
        138000,
        "ROAD",
        ["Red", "Black"],
        ["52", "56"],
        0.15,
    ),
    _part(
        "FR-T67Y",
        "ML Touring Frame",
        "ML ツーリングフレーム",
        "TOURING_FRAMES",
        78000,
        "TOURING",
        ["Yellow"],
        ["50", "54"],
        0.1,
    ),
    _part(
        "PD-M282",
        "LL Mountain Pedal",
        "LL MTBペダル",
        "PEDALS",
        3800,
        "MOUNTAIN",
        demand=2.5,
    ),
    _part(
        "PD-R853",
        "HL Road Pedal",
        "HL ロードペダル",
        "PEDALS",
        14800,
        "ROAD",
        demand=1.0,
    ),
    _part(
        "SE-R581",
        "ML Road Seat/Saddle",
        "ML ロードサドル",
        "SADDLES",
        5800,
        "ROAD",
        demand=2,
    ),
    _part(
        "SE-M940",
        "HL Mountain Seat/Saddle",
        "HL MTBサドル",
        "SADDLES",
        9800,
        "MOUNTAIN",
        demand=1,
    ),
    _part(
        "FW-R762",
        "HL Road Front Wheel",
        "HL ロード フロントホイール",
        "WHEELS",
        32800,
        "ROAD",
        demand=0.5,
    ),
    _part(
        "RW-M423",
        "ML Mountain Rear Wheel",
        "ML MTB リアホイール",
        "WHEELS",
        24800,
        "MOUNTAIN",
        demand=0.6,
    ),
    _part(
        "SB-M891",
        "Men's Bib-Shorts",
        "メンズ ビブショーツ",
        "BIB_SHORTS",
        12800,
        colors=["Multi"],
        sizes=["S", "M", "L"],
        demand=1,
    ),
    _part(
        "CA-1098",
        "AWC Logo Cap",
        "ロゴキャップ",
        "CAPS",
        2400,
        colors=["Multi"],
        demand=4,
    ),
    _part(
        "GL-H102",
        "Half-Finger Gloves",
        "ハーフフィンガーグローブ",
        "GLOVES",
        3200,
        colors=["Black"],
        sizes=["S", "M", "L"],
        demand=3,
    ),
    _part(
        "GL-F110",
        "Full-Finger Gloves",
        "フルフィンガーグローブ",
        "GLOVES",
        4200,
        colors=["Black"],
        sizes=["S", "M", "L"],
        demand=2,
    ),
    _part(
        "LJ-0192",
        "Long-Sleeve Logo Jersey",
        "長袖ロゴジャージ",
        "JERSEYS",
        7800,
        colors=["Multi"],
        sizes=["S", "M", "L", "XL"],
        demand=2,
    ),
    _part(
        "SJ-0194",
        "Short-Sleeve Classic Jersey",
        "半袖クラシックジャージ",
        "JERSEYS",
        6800,
        colors=["Yellow"],
        sizes=["S", "M", "L", "XL"],
        demand=2,
    ),
    _part(
        "SH-M897",
        "Men's Sports Shorts",
        "メンズ スポーツショーツ",
        "SHORTS",
        6800,
        colors=["Black"],
        sizes=["S", "M", "L", "XL"],
        demand=1.5,
    ),
    _part(
        "SO-B909",
        "Mountain Bike Socks",
        "MTBソックス",
        "SOCKS",
        1200,
        colors=["White"],
        sizes=["M", "L"],
        demand=5,
    ),
    _part(
        "TG-W091",
        "Women's Tights",
        "ウィメンズ タイツ",
        "TIGHTS",
        8800,
        colors=["Black"],
        sizes=["S", "M", "L"],
        demand=1,
    ),
    _part(
        "VE-C304",
        "Classic Vest",
        "クラシックベスト",
        "VESTS",
        7800,
        colors=["Blue"],
        sizes=["S", "M", "L"],
        demand=1,
    ),
    _part(
        "RA-H123",
        "Hitch Rack - 4-Bike",
        "ヒッチラック 4台用",
        "BIKE_RACKS",
        19800,
        demand=0.4,
    ),
    _part(
        "ST-1401",
        "All-Purpose Bike Stand",
        "汎用スタンド",
        "BIKE_STANDS",
        14800,
        demand=0.4,
    ),
    _part(
        "WB-H098",
        "Water Bottle - 30 oz.",
        "ウォーターボトル 900ml",
        "BOTTLES_AND_CAGES",
        980,
        demand=8,
    ),
    _part(
        "BC-M005",
        "Mountain Bottle Cage",
        "MTB ボトルケージ",
        "BOTTLES_AND_CAGES",
        1480,
        demand=5,
    ),
    _part(
        "CL-9009",
        "Bike Wash - Dissolver",
        "バイクウォッシュ",
        "CLEANERS",
        1280,
        demand=4,
    ),
    _part(
        "FE-6654",
        "Fender Set - Mountain",
        "MTB フェンダーセット",
        "FENDERS",
        3800,
        uom="SET",
        demand=2,
    ),
    _part(
        "HL-U509",
        "Sport-100 Helmet",
        "スポーツ 100 ヘルメット",
        "HELMETS",
        5980,
        colors=["Red", "Black", "Blue"],
        demand=5,
    ),
    _part(
        "HY-1023",
        "Hydration Pack - 70 oz.",
        "ハイドレーションパック 2L",
        "HYDRATION_PACKS",
        7800,
        demand=1,
    ),
    _part(
        "LT-H902",
        "Headlights - Weatherproof",
        "防水ヘッドライト",
        "LIGHTS",
        4800,
        demand=4,
    ),
    _part("LT-T990", "Taillight", "テールライト", "LIGHTS", 1980, demand=5),
    _part("LO-C100", "Cable Lock", "ケーブルロック", "LOCKS", 2480, demand=6),
    _part(
        "PA-T100",
        "Touring-Panniers, Large",
        "ツーリングパニア L",
        "PANNIERS",
        16800,
        uom="PR",
        demand=0.5,
    ),
    _part("PU-0452", "Minipump", "ミニポンプ", "PUMPS", 2480, demand=4),
    _part(
        "TI-R628",
        "ML Road Tire",
        "ML ロードタイヤ",
        "TIRES_AND_TUBES",
        3980,
        "ROAD",
        demand=6,
    ),
    _part(
        "TI-M267",
        "LL Mountain Tire",
        "LL MTBタイヤ",
        "TIRES_AND_TUBES",
        2980,
        "MOUNTAIN",
        demand=6,
    ),
    _part(
        "TT-R982",
        "Road Tire Tube",
        "ロード チューブ",
        "TIRES_AND_TUBES",
        980,
        "ROAD",
        demand=12,
    ),
    _part(
        "PK-7098",
        "Patch Kit/8 Patches",
        "パッチキット 8枚入",
        "TIRES_AND_TUBES",
        580,
        demand=8,
    ),
    _part(
        "NG-C012",
        "Energy Gel - Citrus, 12 pack",
        "エナジージェル シトラス 12個入",
        "ENERGY_GELS",
        2880,
        uom="BOX",
        tax="REDUCED",
        demand=6,
    ),
    _part(
        "NG-B012",
        "Energy Gel - Berry, 12 pack",
        "エナジージェル ベリー 12個入",
        "ENERGY_GELS",
        2880,
        uom="BOX",
        tax="REDUCED",
        demand=5,
    ),
    _part(
        "NB-N010",
        "Energy Bar - Nuts, 10 pack",
        "エナジーバー ナッツ 10本入",
        "ENERGY_BARS",
        2380,
        uom="BOX",
        tax="REDUCED",
        demand=6,
    ),
    _part(
        "ND-L020",
        "Sports Drink Mix - Lemon, 20 sticks",
        "スポーツドリンク粉末 レモン 20本入",
        "SPORTS_DRINKS",
        1980,
        uom="BOX",
        tax="REDUCED",
        demand=5,
    ),
]

# Models introduced by the product launches the simulator runs twice a year.
LAUNCH_POOL: list[Family] = [
    _bike("Road", 850, 138000, ["Black", "Blue"], ["48", "52", "56"], 0.9),
    _bike("Mountain", 600, 118000, ["Black", "Grey"], ["40", "44", "48"], 0.8),
    _bike("Touring", 4000, 128000, ["Grey"], ["46", "50", "54"], 0.6),
    _bike("Road", 950, 228000, ["Grey", "Red"], ["48", "52", "56", "58"], 0.4),
    _bike("Mountain", 700, 198000, ["Grey"], ["40", "44", "48"], 0.4),
    _part(
        "LT-H950",
        "Headlights - USB Rechargeable",
        "USB充電式ヘッドライト",
        "LIGHTS",
        6800,
        demand=4,
    ),
    _part(
        "HL-A200",
        "Aero-200 Helmet",
        "エアロ 200 ヘルメット",
        "HELMETS",
        12800,
        colors=["White", "Black"],
        demand=2,
    ),
    _part(
        "NG-M012",
        "Energy Gel - Mango, 12 pack",
        "エナジージェル マンゴー 12個入",
        "ENERGY_GELS",
        2980,
        uom="BOX",
        tax="REDUCED",
        demand=4,
    ),
    _part(
        "NB-C010",
        "Energy Bar - Cacao, 10 pack",
        "エナジーバー カカオ 10本入",
        "ENERGY_BARS",
        2480,
        uom="BOX",
        tax="REDUCED",
        demand=4,
    ),
    _part(
        "GL-W120",
        "Winter Gloves",
        "ウィンターグローブ",
        "GLOVES",
        5800,
        colors=["Black"],
        sizes=["S", "M", "L"],
        demand=1.5,
    ),
]

# Which families each launch retires (sell end), by family code.
RETIRE_ORDER = [
    "BK-R750",
    "BK-M500",
    "BK-T3000",
    "LT-H902",
    "HL-U509",
    "NG-C012",
    "GL-F110",
    "BK-R450",
]


def _variant(f: Family, color: str | None, size: str | None) -> tuple[str, str, str]:
    """Product number, Japanese name and English name of one color and size."""
    sku = (
        f.code
        + (COLOR_CODE[color] if color is not None and len(f.colors) > 1 else "")
        + (f"-{size}" if size is not None else "")
    )
    en = (
        f.name_en
        + (f" {color}" if color is not None and f.colors != ("Multi",) else "")
        + (f", {size}" if size is not None else "")
    )
    ja = (
        f.name_ja
        + (
            f" {COLOR_JA[color]}"
            if color is not None and f.colors != ("Multi",)
            else ""
        )
        + (f" {size}" if size is not None else "")
    )
    return sku, ja, en


def expand(f: Family) -> list[dict[str, Any]]:
    """Family → product payloads (without dates), as POST /products wants them."""
    combos = [(c, s) for c in (f.colors or (None,)) for s in (f.sizes or (None,))]
    out = []
    for color, size in combos:
        sku, ja, en = _variant(f, color, size)
        out.append(
            {
                "productNumber": sku,
                "name": ja,
                "nameEn": en,
                "subcategoryCode": f.subcategory,
                "productLine": f.product_line,
                "class": f.cls,
                "style": f.style,
                "productModel": {
                    "productModelCode": f.code,
                    "name": f.name_ja,
                    "nameEn": f.name_en,
                },
                "color": color,
                "size": size,
                "sizeUnitMeasureCode": "CM"
                if size is not None and size.isdigit()
                else None,
                "unitMeasureCode": f.uom,
                "taxCategoryCode": f.tax,
                "weight": None if f.weight_kg is None else f"{f.weight_kg:.2f}",
                "weightUnitMeasureCode": None if f.weight_kg is None else "KG",
                "listPrice": str(f.list_price),
                "_family": f.code,
                "_demand": f.demand / len(combos) ** 0.5,
            }
        )
    return out


def standard_cost(rng: random.Random, list_price: int) -> int:
    return int(list_price * rng.uniform(0.42, 0.58) // 10 * 10)


# Price list factors against list price (掛率). PL-US-DIST is converted to USD.
PRICE_LIST_FACTOR = {
    "PL-JP-DEALER": 0.68,
    "PL-JP-MASS": 0.60,
    "PL-JP-EC": 0.64,
    "PL-JP-CORP": 0.78,
    "PL-US-DIST": 0.52,
}


def price_for(price_list: str, list_price: float, usd_rate: float) -> str:
    p = list_price * PRICE_LIST_FACTOR[price_list]
    if price_list == "PL-US-DIST":
        return f"{p / usd_rate:.2f}"
    return str(int(p // 10 * 10))
