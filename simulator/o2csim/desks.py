"""部門ごとの API クライアント。1 つの部門が 1 つの OAuth2 クライアントとして動作する。

再実行しても重複しないように、作成の冪等キーは実行 ID と業務キーから導出し、完了済みの
状態遷移は省略する。
"""

from __future__ import annotations

import uuid
from collections.abc import Callable, Mapping
from typing import TypeVar

import httpx
from o2c import ApiError, O2CClient, Resource

T = TypeVar("T")

SECRETS = {
    # クライアント ID → シークレットを保持する環境変数
    "sim-product-desk": "SIM_PRODUCT_DESK_SECRET",
    "sim-sales-desk": "SIM_SALES_DESK_SECRET",
    "sim-credit-desk": "SIM_CREDIT_DESK_SECRET",
    "sim-warehouse": "SIM_WAREHOUSE_SECRET",
    "sim-billing": "SIM_BILLING_SECRET",
    "sim-ar": "SIM_AR_SECRET",
    "sim-finance": "SIM_FINANCE_SECRET",
}


class Desks:
    def __init__(self, secrets: Mapping[str, str], run_id: str) -> None:
        self.calls = 0  # トークンの取得と再試行を含む HTTP 要求の数
        self._ns = uuid.uuid5(uuid.NAMESPACE_URL, f"urn:awj:o2csim:{run_id}")
        self._http = httpx.Client(timeout=30, event_hooks={"request": [self._count]})

        def desk(client_id: str) -> O2CClient:
            # auth_type を固定し、実行環境の O2C_TOKEN などで別の ID にならないようにする
            return O2CClient(
                client_id=client_id,
                client_secret=secrets[client_id],
                auth_type="oauth-m2m",
                http=self._http,
            )

        self.product = desk("sim-product-desk")
        self.sales = desk("sim-sales-desk")
        self.credit = desk("sim-credit-desk")
        self.warehouse = desk("sim-warehouse")
        self.billing = desk("sim-billing")
        self.ar = desk("sim-ar")
        self.finance = desk("sim-finance")

    def close(self) -> None:
        self._http.close()

    def key(self, business_key: str) -> str:
        """業務キーから導出した冪等キー。同じ日を再実行すると、API は以前の応答を返す。"""
        return str(uuid.uuid5(self._ns, business_key))

    def _count(self, request: httpx.Request) -> None:
        self.calls += 1


def change(
    get: Callable[[str], Resource[T]],
    act: Callable[..., Resource[T]],
    name: str,
    *args: object,
    skip_if: Callable[[T], bool] | None = None,
) -> T:
    """リソースを取得し、その ETag を付けて act(name, *args) を呼び出す。

    先に更新されていた場合は取得し直す。skip_if が完了済みと判定した場合は、現在の内容を返す。
    再実行や応答の消失で完了済みになっていることがあるため、後続の予約は省略してはならない。
    """
    for attempt in range(3):
        current = get(name)
        if skip_if is not None and skip_if(current.body):
            return current.body
        try:
            return act(name, *args, etag=current.etag).body
        except ApiError as e:
            if e.status != 412 or attempt == 2:
                raise
    raise AssertionError("unreachable")
