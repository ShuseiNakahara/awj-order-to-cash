"""AWJ の受注から入金までの業務を、API だけを使用して再現する離散イベントシミュレーション。

シミュレーションの 1 日は次のように進む。
  1. begin_day() が、その日に外部から発生するイベントをキューに入れる。受注、朝の為替レート、
     締日後の請求処理、月次締め、新商品の発売、価格改定、テリトリーの再編、新規取引、取引終了である。
  2. イベントを時刻順に実行する。ハンドラーは、それぞれ 1 つの部門 (部門ごとに 1 つの OAuth2
     クライアント) として動作し、後続のイベントを予約することがある。
     受注確定 → N 営業日後に出荷 → 配達 → 場合により返品、
     請求書 → 支払期日の前後に得意先が支払い → 債権担当が入金を確認して消込、と続く。
  3. end_day() が状態ファイルを保存する。

乱数は、begin_day() では日付、ハンドラーではイベントの日時と連番で初期化した生成器から得る。作成の POST
には常に、決定的に導出した Idempotency-Key を付ける。そのため、異常終了した日を再実行しても同じ呼び出しに
なり、API は以前の結果を返す。ハンドラーは、前回の実行で API の状態が進んでいても、同じ後続のイベントを
予約しなければならない。
"""

from __future__ import annotations

import heapq
import logging
import random
import time
from collections.abc import Callable
from datetime import date, datetime, timedelta

from o2c import ApiError

from o2csim import (
    catalog,
    credit,
    customers,
    finance,
    jpcal,
    market,
    payments,
    products,
    receivables,
    sales,
    warehouse,
)
from o2csim.market import SEGMENTS
from o2csim.products import VOLUME_OFFER
from o2csim.sim import Sim
from o2csim.values import JST, at

log = logging.getLogger(__name__)

# イベントの種類と、それを処理する関数
HANDLERS: dict[str, Callable[..., None]] = {
    "fx": finance.on_fx,
    "fiscal_close": finance.on_fiscal_close,
    "order": sales.on_order,
    "cancel": sales.on_cancel,
    "onboard": customers.on_onboard,
    "deactivate": customers.on_deactivate,
    "rename": customers.on_rename,
    "realign": customers.on_realign,
    "price_revision": products.on_price_revision,
    "list_price_update": products.on_list_price_update,
    "launch": products.on_launch,
    "credit_desk": credit.on_credit_desk,
    "credit_review": credit.on_credit_review,
    "fulfil": warehouse.on_fulfil,
    "deliver": warehouse.on_deliver,
    "return_request": warehouse.on_return_request,
    "return_receive": warehouse.on_return_receive,
    "return_reject": warehouse.on_return_reject,
    "billing_run": payments.on_billing_run,
    "pay": payments.on_pay,
    "identify": receivables.on_identify,
    "apply": receivables.on_apply,
}


def process_until(
    sim: Sim,
    limit: str,
    wait: Callable[[str], None] | None = None,
    save_each: bool = False,
) -> None:
    q = sim.s["queue"]
    while q and q[0][0] <= limit:
        when, seq, kind, payload = q[0]
        if wait:
            wait(when)
        heapq.heappop(q)
        sim.today = date.fromisoformat(when[:10])
        sim.rng = random.Random(f"{sim.s['seed']}:{when}:{seq}")
        try:
            HANDLERS[kind](sim, when, **payload)
            sim.stats[kind] += 1
        except ApiError as e:
            if e.status >= 500 or e.status in (401, 403):
                raise
            sim.stats[f"rejected:{kind}:{e.status}"] += 1
            log.warning("%s %s rejected: %s", when, kind, e)
        if save_each:
            sim.save()


def setup(sim: Sim, start: date) -> None:
    """稼働開始時に一度だけ行う設定: 参照データの確認、月次締め、カタログ、価格、得意先。"""
    rng = random.Random(f"{sim.s['seed']}:setup")
    sim.today = start
    customers.load_organisation(sim)
    finance.close_past_periods(sim, start)

    sim.s["usd"] = round(rng.uniform(140, 155), 2)
    finance.put_fx(sim, jpcal.previous_business_day(start, inclusive=False, bank=True))

    launched = start - timedelta(days=400)
    for fam in catalog.BASE_FAMILIES:
        products.create_family(sim, fam, launched, rng)
    products.post_prices(
        sim, list(sim.s["products"]), start - timedelta(days=30), "setup"
    )
    products.create_offer(
        sim,
        VOLUME_OFFER,
        "自転車 20台以上の数量値引",
        "0.05",
        "Volume Discount",
        start - timedelta(days=30),
        date(2099, 12, 31),
        [n for n, p in sim.s["products"].items() if p["category"] == "BIKES"],
        min_qty=20,
    )

    scale = sim.s["scale"]
    for seg, conf in SEGMENTS.items():
        for _ in range(max(conf["min"], round(conf["n"] * scale))):
            onboarded = start - timedelta(days=rng.randint(60, 3650))
            customers.onboard(sim, seg, rng, onboarded, initial=True)
    sim.s["day"] = (start - timedelta(days=1)).isoformat()
    sim.save()
    log.info(
        "setup done: %d products, %d customers, %d API calls",
        len(sim.s["products"]),
        len(sim.s["customers"]),
        sim.desks.calls,
    )


def begin_day(sim: Sim, d: date) -> None:
    if sim.s["built_day"] == d.isoformat():
        return
    sim.rng = random.Random(f"{sim.s['seed']}:{d.isoformat()}")
    sim.today = d
    bday, bank = jpcal.is_business_day(d), jpcal.is_bank_business_day(d)
    if bank:
        sim.push(at(d, 8, 30), "fx")
    if bday:
        _schedule_billing_runs(sim, d)
        _schedule_desk_work(sim, d)
        customers.churn(sim, d)
    market.arrivals(sim, d)
    sim.s["built_day"] = d.isoformat()


def _schedule_billing_runs(sim: Sim, d: date) -> None:
    """翌営業日が今日にあたる締日ごとに、請求処理を 1 回実行する。"""
    for back in range(1, 10):
        c = d - timedelta(days=back)
        if jpcal.next_business_day(c, inclusive=False) != d:
            break
        if c.day == 20 or c == jpcal.month_end(c):
            sim.push(at(d, 9, 0), "billing_run", closing=c.isoformat())


def _schedule_desk_work(sim: Sim, d: date) -> None:
    """この営業日にあたる、月次、四半期、年次の定例処理。"""
    if d == jpcal.nth_business_day(d.year, d.month, 3):
        sim.push(at(d, 17, 0), "fiscal_close")
    sim.push(at(d, 10, 0), "credit_desk")
    if d.month in (1, 4, 7, 10) and d == jpcal.nth_business_day(d.year, d.month, 1):
        sim.push(at(d, 15, 0), "credit_review")
    if d.month in (2, 8) and d == jpcal.nth_business_day(d.year, d.month, 1):
        sim.push(at(d, 10, 0), "launch")
    if d.month == 3 and d == jpcal.nth_business_day(d.year, 3, 1):
        sim.push(at(d, 10, 30), "price_revision")
    if d.month == 4 and d == jpcal.nth_business_day(d.year, 4, 1):
        sim.push(at(d, 8, 0), "list_price_update")
        sim.push(at(d, 9, 0), "realign")


def end_day(sim: Sim, d: date) -> None:
    sim.s["day"] = d.isoformat()
    for k, v in sim.stats.items():
        sim.s["totals"][k] = sim.s["totals"].get(k, 0) + v
    log.info(
        "%s %s calls=%d %s",
        d.isoformat(),
        "B" if jpcal.is_business_day(d) else "-",
        sim.desks.calls,
        " ".join(f"{k}={v}" for k, v in sorted(sim.stats.items())),
    )
    sim.stats.clear()
    sim.save()


def run_backfill(sim: Sim, until: date) -> None:
    d = date.fromisoformat(sim.s["day"]) + timedelta(days=1)
    while d <= until:
        begin_day(sim, d)
        process_until(sim, at(d, 23, 59))
        end_day(sim, d)
        d += timedelta(days=1)


def run_live(sim: Sim, speed: float = 1.0) -> None:
    """実時間 (JST) に追従する。speed が 1 より大きい場合、シミュレーション上の時計は実時間より速く進む。"""
    anchor_wall = time.time()
    anchor_sim = datetime.now(JST).replace(tzinfo=None)
    last = date.fromisoformat(sim.s["day"])
    if last < anchor_sim.date() - timedelta(days=1):
        log.info("catching up from %s with backfill", last)
        run_backfill(sim, anchor_sim.date() - timedelta(days=1))

    def sim_now() -> datetime:
        return anchor_sim + timedelta(seconds=(time.time() - anchor_wall) * speed)

    def wait(when: str) -> None:
        target = datetime.fromisoformat(when)
        while (lag := (target - sim_now()).total_seconds()) > 0:
            time.sleep(min(lag / speed, 5))

    while True:
        d = date.fromisoformat(sim.s["day"]) + timedelta(days=1)
        begin_day(sim, d)
        sim.save()
        process_until(sim, at(d, 23, 59), wait=wait, save_each=True)
        while sim_now() < datetime(d.year, d.month, d.day) + timedelta(days=1):
            time.sleep(
                min(
                    5,
                    max(
                        0.1,
                        (
                            (datetime(d.year, d.month, d.day) + timedelta(days=1))
                            - sim_now()
                        ).total_seconds()
                        / speed,
                    ),
                )
            )
        end_day(sim, d)
