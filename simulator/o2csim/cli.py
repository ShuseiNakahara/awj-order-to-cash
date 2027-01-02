"""o2csim: generate realistic order-to-cash activity through the AWJ API.

  o2csim init     --start 2024-04-01 [--scale 0.01] [--seed 42]   one-time go-live set-up
  o2csim backfill --until 2025-03-31                              simulate past business days quickly
  o2csim live     [--speed 1]                                     follow the wall clock (JST)

Configuration comes from the environment (see .env.example):
  O2C_API_URL        default http://localhost:8080/api/v1
  O2C_DISCOVERY_URL  default http://localhost:8180/realms/awj/.well-known/openid-configuration
  SIM_*_SECRET       one client secret per desk
"""

from __future__ import annotations

import argparse
import logging
import os
import sys
from datetime import date, datetime, timedelta
from pathlib import Path

from o2csim import engine
from o2csim.desks import SECRETS, Desks
from o2csim.model import State
from o2csim.sim import Sim
from o2csim.values import JST


def _desks(state: State) -> Desks:
    missing = [env for env in SECRETS.values() if not os.environ.get(env, "")]
    if missing:
        sys.exit(f"missing client secrets in the environment: {', '.join(missing)}")
    secrets = {client_id: os.environ[env] for client_id, env in SECRETS.items()}
    return Desks(secrets, state["run_id"])


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(
        prog="o2csim",
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument(
        "--state",
        type=Path,
        default=Path("o2csim-state.json"),
        help="simulation state file",
    )
    ap.add_argument("-v", "--verbose", action="store_true")
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser(
        "init", help="go-live set-up: catalog, prices, customers, period close"
    )
    p.add_argument(
        "--start",
        type=date.fromisoformat,
        required=True,
        help="first simulated business date",
    )
    p.add_argument(
        "--scale", type=float, default=0.01, help="1.0 ≈ 400k order lines a year"
    )
    p.add_argument("--seed", type=int, default=42)
    p = sub.add_parser(
        "backfill", help="simulate days up to --until (default: yesterday, JST)"
    )
    p.add_argument("--until", type=date.fromisoformat)
    p = sub.add_parser("live", help="run continuously against the wall clock")
    p.add_argument(
        "--speed", type=float, default=1.0, help="simulated seconds per real second"
    )
    sub.add_parser("status", help="print progress counters from the state file")
    args = ap.parse_args(argv)

    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s %(message)s",
    )
    logging.getLogger("httpx").setLevel(logging.WARNING)

    if args.cmd == "init":
        if args.state.exists():
            sys.exit(f"{args.state} exists; remove it to start a new simulation")
        state = Sim.new_state(args.seed, args.scale, args.start)
        sim = Sim(_desks(state), args.state, state)
        engine.setup(sim, args.start)
        return
    if not args.state.exists():
        sys.exit(f"{args.state} not found; run 'o2csim init' first")
    state = Sim.load(args.state)
    if args.cmd == "status":
        print(
            f"run {state['run_id']}: simulated through {state['day']}, {len(state['customers'])} customers, "
            f"{len(state['products'])} SKUs, {len(state['queue'])} queued events"
        )
        for k, v in sorted(state["totals"].items()):
            print(f"  {k:32} {v}")
        return
    desks = _desks(state)
    sim = Sim(desks, args.state, state)
    try:
        if args.cmd == "backfill":
            until = args.until or (datetime.now(JST).date() - timedelta(days=1))
            engine.run_backfill(sim, until)
        else:
            engine.run_live(sim, args.speed)
    finally:
        desks.close()


if __name__ == "__main__":
    main()
