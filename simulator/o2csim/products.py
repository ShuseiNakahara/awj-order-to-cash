"""商品部門と、価格を管理する営業部門の業務。発売と終売、価格改定、特売を扱う。"""

from __future__ import annotations

import random
from datetime import date, timedelta

from o2csim import catalog, jpcal, names
from o2csim.desks import change
from o2csim.sim import Sim
from o2csim.values import D, money

VOLUME_OFFER = "VOL-BIKE-20"


def create_family(
    sim: Sim, fam: catalog.Family, sell_start: date, rng: random.Random
) -> list[str]:
    skus: list[str] = []
    for p in catalog.expand(fam):
        sku = f"products/{p['_sku']}"
        cost = catalog.standard_cost(rng, fam.list_price)
        body = {k: v for k, v in p.items() if not k.startswith("_")}
        sim.s["next_jan"] = sim.s.get("next_jan", 0) + 1
        body.update(
            listPrice=money(D(fam.list_price), "JPY"),
            standardCost=money(D(cost), "JPY"),
            firstSellDate=sell_start.isoformat(),
            janCode=names.jan_code("4599999", sim.s["next_jan"]),
        )
        product = sim.desks.product.products.create(
            p["_sku"], body, idempotency_key=sim.desks.key(f"product:{sku}")
        ).body
        sim.s["products"][sku] = {
            "family": fam.code,
            "category": product["categoryCode"],
            "list": fam.list_price,
            "start": sell_start.isoformat(),
            "end": None,
            "demand": p["_demand"],
        }
        skus.append(sku)
    sim.s["families"][fam.code] = skus
    return skus


def post_prices(
    sim: Sim,
    skus: list[str],
    start_date: date,
    tag: str,
    factor: dict[str, float] | None = None,
) -> None:
    for pl in catalog.PRICE_LIST_FACTOR:
        currency = "USD" if pl == "PL-US-DIST" else "JPY"
        prices = [
            {
                "product": s,
                "unitPrice": money(
                    D(
                        catalog.price_for(
                            pl,
                            sim.s["products"][s]["list"] * (factor or {}).get(s, 1.0),
                            sim.s["usd"],
                        )
                    ),
                    currency,
                ),
            }
            for s in skus
        ]
        for i in range(0, len(prices), 200):
            sim.desks.sales.prices.revise(
                f"priceLists/{pl}",
                {
                    "firstDate": start_date.isoformat(),
                    "prices": prices[i : i + 200],
                },
                idempotency_key=sim.desks.key(f"prices:{pl}:{start_date}:{tag}:{i}"),
            )


def create_offer(
    sim: Sim,
    code: str,
    description: str,
    rate: str,
    kind: str,
    start: date,
    end: date,
    products: list[str],
    min_qty: int = 0,
) -> None:
    sim.desks.sales.special_offers.create(
        code,
        {
            "description": description,
            "discountRate": {"value": rate},
            "offerType": kind,
            "category": "Reseller",
            "firstDate": start.isoformat(),
            "lastDate": end.isoformat(),
            "minQuantity": min_qty,
            "products": products,
        },
        idempotency_key=sim.desks.key(f"offer:{code}"),
    )


def on_price_revision(sim: Sim, when: str) -> None:
    """3月に登録し、4月1日から適用する。自転車は 2〜5%、その他は 0〜3% の値上げ。"""
    rng, d = sim.rng, sim.today
    eff = date(d.year, 4, 1)
    factor: dict[str, float] = {}
    for sku, p in sim.s["products"].items():
        if p["end"] is None or p["end"] >= eff.isoformat():
            factor[sku] = 1 + (
                rng.uniform(0.02, 0.05)
                if p["category"] == "BIKES"
                else rng.uniform(0.0, 0.03)
            )
    fam_factor: dict[str, float] = {}
    for (
        sku,
        f,
    ) in factor.items():  # ファミリーごとに 1 つの改定率を使用し、サイズと色による価格差が生じないようにする
        fam = sim.s["products"][sku]["family"]
        factor[sku] = fam_factor.setdefault(fam, f)
    sim.s["pending_list"] = {
        sku: round(sim.s["products"][sku]["list"] * f / 100) * 100
        for sku, f in factor.items()
    }
    post_prices(
        sim,
        list(factor),
        eff,
        f"rev{eff.year}",
        {s: sim.s["pending_list"][s] / sim.s["products"][s]["list"] for s in factor},
    )


def on_list_price_update(sim: Sim, when: str) -> None:
    products = sim.desks.product.products
    pending = sim.s.pop("pending_list", {})
    eff = date(sim.today.year, 4, 1)
    for sku, lp in pending.items():
        p = sim.s["products"][sku]
        cost = int(lp * sim.rng.uniform(0.42, 0.58) // 10 * 10)
        price = {
            "listPrice": money(D(lp), "JPY"),
            "standardCost": money(D(cost), "JPY"),
            "effectiveDate": eff.isoformat(),
        }
        change(products.get, products.revise_price, sku, price)
        p["list"] = lp


def on_launch(sim: Sim, when: str) -> None:
    d = sim.today
    products = sim.desks.product.products
    start = jpcal.month_end(d) + timedelta(days=1)
    if sim.s["next_launch"] < len(catalog.LAUNCH_POOL):
        for _ in range(
            2
        ):  # 候補が残っている限り、1 回の発売で自転車 1 件と、用品または栄養補助食品 1 件を追加する
            if sim.s["next_launch"] >= len(catalog.LAUNCH_POOL):
                break
            fam = catalog.LAUNCH_POOL[sim.s["next_launch"]]
            sim.s["next_launch"] += 1
            skus = create_family(sim, fam, start, sim.rng)
            post_prices(sim, skus, start, f"launch:{fam.code}")
            if sim.s["products"][skus[0]]["category"] == "BIKES":
                for sku in skus:
                    sim.desks.sales.special_offers.add_product(
                        f"specialOffers/{VOLUME_OFFER}",
                        {"product": sku},
                        idempotency_key=sim.desks.key(f"offer:{VOLUME_OFFER}:{sku}"),
                    )
    if sim.s["next_retire"] < len(catalog.RETIRE_ORDER):
        fam = catalog.RETIRE_ORDER[sim.s["next_retire"]]
        sim.s["next_retire"] += 1
        end = start + timedelta(days=60)
        for sku in sim.s["families"].get(fam, []):
            change(
                products.get,
                products.update,
                sku,
                {"lastSellDate": end.isoformat()},
            )
            sim.s["products"][sku]["end"] = end.isoformat()
        create_offer(
            sim,
            f"CLR-{fam}",
            f"販売終了品の処分 ({fam})",
            "0.20",
            "Discontinued Product",
            start,
            end,
            sim.s["families"][fam],
        )
