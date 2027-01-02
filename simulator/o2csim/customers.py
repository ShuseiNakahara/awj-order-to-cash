"""得意先と担当組織の変化。新規取引、取引終了、社名変更、テリトリーの再編を扱う。"""

from __future__ import annotations

import random
from datetime import date, timedelta
from typing import Any, TypedDict

from o2csim import credit, names
from o2csim.desks import change
from o2csim.market import SEGMENTS, poisson
from o2csim.model import PayProfile
from o2csim.sim import Sim
from o2csim.values import at


class Realignment(TypedDict):
    states: list[str]
    to: str


# テリトリーの再編は、開始後の各年度の4月1日に、順に 1 件ずつ実施する。
REALIGNMENTS: list[Realignment] = [
    {
        "states": ["stateProvinces/JP-15", "stateProvinces/JP-20"],
        "to": "salesTerritories/JP-EAST",
    },  # 新潟・長野を東日本へ
    {
        "states": ["stateProvinces/JP-24"],
        "to": "salesTerritories/JP-WEST",
    },  # 三重を西日本へ
    {
        "states": [
            "stateProvinces/JP-16",
            "stateProvinces/JP-17",
            "stateProvinces/JP-18",
        ],
        "to": "salesTerritories/JP-WEST",
    },  # 北陸を西日本へ
]


def load_organisation(sim: Sim) -> None:
    """参照データを確認し、営業担当者とテリトリーを保持する。"""
    territories = sim.desks.product.sales_territories.list()
    missing = {
        f"salesTerritories/{t}" for t in ("JP-EAST", "JP-CENTRAL", "JP-WEST", "APAC")
    } - {t["name"] for t in territories}
    if missing:
        raise SystemExit(
            f"bootstrap_org.sql has not been loaded (missing territories {missing})"
        )
    employees = sim.desks.product.employees.list()
    for e in employees:
        territory = e.get("salesTerritory")
        if territory is not None and e["active"]:
            sim.s["employees"].setdefault(territory, []).append(e["name"])

    provinces = sim.desks.product.state_provinces.list()
    sim.s["province_territory"] = {p["name"]: p["salesTerritory"] for p in provinces}


def churn(sim: Sim, d: date) -> None:
    """新規取引、取引縮小、社名変更。年間の発生率を営業日に配分する。

    発生率には、規模を小さくしても下回らない最小値がある。小規模なシミュレーションでも、
    ディメンションの履歴 (SCD の題材) が毎年発生するようにするためである。
    """
    rng = sim.rng
    _schedule_onboarding(sim, d)
    live = [
        (code, c)
        for code, c in sim.s["customers"].items()
        if c["active"] and c["wind_down"] is None
    ]
    dealers = sum(1 for _, c in live if c["segment"] == "SPECIALTY_DEALER") or 1
    limited = sum(1 for _, c in live if c["legal_form"] == "有限会社") or 1
    p_wind = max(0.035, 2.0 / dealers) / 245  # 廃業・取引縮小: 少なくとも年に約 2 件
    p_rename = max(0.02, 1.0 / limited) / 245  # 組織変更: 少なくとも年に約 1 件
    for code, c in live:
        if c["segment"] == "SPECIALTY_DEALER" and rng.random() < p_wind:
            c["wind_down"] = d.isoformat()  # 受注はすぐに停止し、口座は後日閉鎖する
            sim.push(
                at(d + timedelta(days=rng.randint(90, 150)), 10, 0),
                "deactivate",
                customer=code,
            )
        elif c["legal_form"] == "有限会社" and rng.random() < p_rename:
            sim.push(at(d, 10, 15), "rename", customer=code)


def _schedule_onboarding(sim: Sim, d: date) -> None:
    rng, scale = sim.rng, sim.s["scale"]
    for seg, conf in SEGMENTS.items():
        share = 0.06 if seg != "OVERSEAS_DISTRIBUTOR" else 0.1
        yearly_new = max(
            conf["n"] * scale * share, 4.0 if seg == "SPECIALTY_DEALER" else 0.5
        )
        for _ in range(poisson(rng, yearly_new / 245)):
            sim.push(at(d, 11, rng.randint(0, 59)), "onboard", segment=seg)


def onboard(
    sim: Sim, seg: str, rng: random.Random, onboarded: date, initial: bool = False
) -> str:
    conf = SEGMENTS[seg]
    code = f"C{sim.s['next_customer']:06d}"
    sim.s["next_customer"] += 1
    name, kana, payer = _unused_name(sim, seg, rng)
    legal = next((f for f in names.LEGAL_FORMS if f in name), None)
    term = rng.choices(list(conf["terms"]), weights=list(conf["terms"].values()))[0]
    channel = rng.choices(
        list(conf["channels"]), weights=list(conf["channels"].values())
    )[0]
    overseas = next((o for o in names.OVERSEAS if o[0] == name), None)
    addresses, contact, state = _addresses(sim, seg, rng, code, overseas)
    territory = sim.s["province_territory"][state]
    sales_person = rng.choice(sim.s["employees"].get(territory, [None]))
    size = rng.lognormvariate(0, 0.6)  # この得意先の受注の大きさ
    rate = conf["rate"] * rng.lognormvariate(0, 0.5)
    body = {
        "title": name,
        "titleKana": kana or None,
        "corporateNumber": names.corporate_number(rng)
        if seg != "OVERSEAS_DISTRIBUTOR"
        else None,
        "customerSegment": seg,
        "salesTerritory": territory,
        "salesEmployee": sales_person,
        "priceList": f"priceLists/{conf['pl']}",
        "paymentTermCode": term,
        "currencyCode": "USD" if seg == "OVERSEAS_DISTRIBUTOR" else "JPY",
        "taxTreatment": "EXPORT" if seg == "OVERSEAS_DISTRIBUTOR" else "DOMESTIC",
        "invoiceDeliveryMethod": {
            "MASS_RETAILER": "EDI",
            "ECOMMERCE": "PORTAL",
            "OVERSEAS_DISTRIBUTOR": "EMAIL",
        }.get(seg, rng.choice(["EMAIL", "EMAIL", "POST"])),
        "onboardDate": onboarded.isoformat(),
        "payerAliases": [payer],
        "addresses": addresses,
        "contacts": [contact],
    }
    sim.desks.sales.customers.create(
        code, body, idempotency_key=sim.desks.key(f"customer:{code}")
    )
    limit = _credit_limit(seg, rng, size, rate)
    customer = f"customers/{code}"
    credit.set_credit_limit(sim, customer, limit)
    late = rng.random() < (0.12 if seg == "SPECIALTY_DEALER" else 0.05)
    sim.s["customers"][customer] = {
        "name": name,
        "legal_form": legal,
        "segment": seg,
        "territory": territory,
        "state": state,
        "sales_person": sales_person,
        "term": term,
        "currency": body["currencyCode"],
        "channel": channel,
        "ship_to": [
            a["addressCode"] for a in addresses if "SHIPPING" in a["addressTypes"]
        ],
        "payer": payer,
        "rate": rate,
        "size": size,
        "limit": limit,
        "active": True,
        "wind_down": None,
        "ready": (
            onboarded if initial else onboarded + timedelta(days=rng.randint(7, 30))
        ).isoformat(),
        "pay": _pay_profile(seg, rng, late),
        "sales": {},
        "cms": [],
        "price_off": rng.random() < 0.15,
    }
    return customer


def _unused_name(sim: Sim, seg: str, rng: random.Random) -> tuple[str, str, str]:
    """まだ得意先ではない会社の、名称、カナ、振込名義。"""
    for _ in range(20):
        name, kana, payer = names.company(rng, seg)
        if name not in sim.s["used_names"]:
            break
    else:
        name = f"{name} 第{sim.s['next_customer'] % 100}"
    sim.s["used_names"].append(name)
    return name, kana, payer


def _credit_limit(seg: str, rng: random.Random, size: float, rate: float) -> int:
    """予想購入額の約 2〜3 か月分。一部は意図的に小さくする。"""
    monthly = (
        {
            "SPECIALTY_DEALER": 1.2e6,
            "MASS_RETAILER": 6e7,
            "ECOMMERCE": 1.5e7,
            "CORPORATE": 8e6,
            "OVERSEAS_DISTRIBUTOR": 3e7,
        }[seg]
        * size
        * rate
        / SEGMENTS[seg]["rate"]
    )
    return (
        int(monthly * rng.choice([1.2, 2.5, 2.5, 3, 3.5]) // 100000 * 100000) or 300000
    )


def _pay_profile(seg: str, rng: random.Random, late: bool) -> PayProfile:
    return {
        "late": late,
        "late_days": rng.randint(5, 40),
        "chronic": late and rng.random() < 0.4,
        "fee": seg in ("SPECIALTY_DEALER", "CORPORATE")
        and rng.random() < 0.45
        or seg == "OVERSEAS_DISTRIBUTOR"
        and rng.random() < 0.5,
        "prev_bday": rng.random() < 0.7,
        "mismatch": rng.choice([0.0, 0.0, 0.02, 0.05, 0.15]),
        "electronic": seg in ("MASS_RETAILER", "CORPORATE") and rng.random() < 0.3,
    }


def _addresses(
    sim: Sim,
    seg: str,
    rng: random.Random,
    code: str,
    overseas: tuple[str, str, str, str] | None,
) -> tuple[list[dict[str, Any]], dict[str, str], str]:
    """住所、連絡先 1 件、テリトリーを決める都道府県・州 (例: stateProvinces/JP-13)。"""

    def address(
        suffix: str,
        types: list[str],
        label: str,
        pref: tuple[str, str, str] | None = None,
    ) -> dict[str, Any]:
        a = {
            "addressCode": f"{code}-{suffix}",
            "addressTypes": types,
            "addressee": label,
        }
        if overseas is not None:
            return {
                **a,
                "stateProvince": f"stateProvinces/{overseas[1]}-{overseas[2]}",
                "city": overseas[3],
                "addressLine1": f"{rng.randint(10, 9999)} Harbor Blvd",
            }
        p = pref or names.weighted_prefecture(rng)
        return {
            **a,
            "postalCode": names.postal_code(rng, p[0]),
            "stateProvince": f"stateProvinces/JP-{p[0]}",
            "city": p[2],
            "addressLine1": names.address(rng),
        }

    if overseas is not None:
        contact: dict[str, str] = {
            "contactType": "PURCHASING_MANAGER",
            "familyName": rng.choice(["Smith", "Chen", "Lee", "Brown"]),
            "givenName": rng.choice(["Alex", "Kim", "Jordan", "Robin"]),
            "emailAddress": f"ap@{code.lower()}.example.com",
        }
    else:
        contact = {
            "contactType": "OWNER"
            if seg == "SPECIALTY_DEALER"
            else "ACCOUNTING_MANAGER",
            "familyName": rng.choice(names.SURNAMES)[0],
            "givenName": rng.choice(["太郎", "花子", "健", "美咲", "誠"]),
            "emailAddress": f"keiri@{code.lower()}.example.jp",
            "phoneNumber": f"0{rng.randint(3, 99)}-0{rng.randint(100, 999)}-{rng.randint(0, 9999):04d}",
        }
    if seg == "MASS_RETAILER":
        out = [address("HQ", ["BILLING"], "本社経理部")]
        out += [
            address(
                f"DC-{i:02d}",
                ["SHIPPING"],
                f"{['東日本', '西日本', '中部', '九州'][i - 1]}物流センター",
                pref=next(
                    p
                    for p in names.PREFECTURES
                    if p[0] == ["11", "27", "23", "40"][i - 1]
                ),
            )
            for i in range(1, rng.randint(2, 4) + 1)
        ]
    elif seg == "ECOMMERCE":
        out = [
            address("HQ", ["BILLING"], "本社"),
            address("FC-01", ["SHIPPING"], "フルフィルメントセンター"),
        ]
    else:
        out = [
            address(
                "HQ",
                ["BILLING", "SHIPPING"],
                "本社" if seg != "SPECIALTY_DEALER" else "本店",
            )
        ]
    return out, contact, out[0]["stateProvince"]


def _update_customer(sim: Sim, customer: str, patch: dict[str, Any]) -> None:
    customers = sim.desks.sales.customers
    change(customers.get, customers.update, customer, patch)


def on_onboard(sim: Sim, when: str, segment: str) -> None:
    onboard(sim, segment, sim.rng, sim.today)


def on_deactivate(sim: Sim, when: str, customer: str) -> None:
    _update_customer(sim, customer, {"active": False})
    sim.s["customers"][customer]["active"] = False


def on_rename(sim: Sim, when: str, customer: str) -> None:
    """有限会社 → 株式会社 (組織変更)。振込名義も変わるが、新しい名義はまだ登録されていない。"""
    c = sim.s["customers"][customer]
    core = c["name"].replace("有限会社", "")
    prefix = c["name"].startswith("有限会社")
    new = ("株式会社" + core) if prefix else (core + "株式会社")
    _update_customer(sim, customer, {"title": new})
    c["name"], c["legal_form"] = new, "株式会社"
    c["payer"] = c["payer"].replace("ﾕ)", "ｶ)").replace("(ﾕ", "(ｶ")


def on_realign(sim: Sim, when: str) -> None:
    """4月1日のテリトリーの再編と、営業担当者の交代 (SCD タイプ 2 の題材)。"""
    rng = sim.rng
    idx = sim.s["realign_index"]
    move = REALIGNMENTS[idx] if idx < len(REALIGNMENTS) else None
    if move:
        sim.s["realign_index"] += 1
        provinces = sim.desks.sales.state_provinces
        for state in move["states"]:
            change(
                provinces.get,
                provinces.update,
                state,
                {"salesTerritory": move["to"]},
            )
            sim.s["province_territory"][state] = move["to"]
    for code, c in sim.s["customers"].items():
        if not c["active"] or c["segment"] == "OVERSEAS_DISTRIBUTOR":
            continue
        patch: dict[str, str] = {}
        if move and c["state"] in move["states"] and c["territory"] != move["to"]:
            patch["salesTerritory"] = move["to"]
            patch["salesEmployee"] = rng.choice(sim.s["employees"][move["to"]])
        elif rng.random() < 0.1:
            others = [
                e
                for e in sim.s["employees"].get(c["territory"], [])
                if e != c["sales_person"]
            ]
            if others:
                patch["salesEmployee"] = rng.choice(others)
        if patch:
            _update_customer(sim, code, patch)
            c["territory"] = patch.get("salesTerritory", c["territory"])
            c["sales_person"] = patch.get("salesEmployee", c["sales_person"])
