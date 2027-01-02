"""SDK の入口。"""

from __future__ import annotations

from typing import Unpack

import httpx

from o2c import services
from o2c.config import Config, Options
from o2c.credentials import default_credentials
from o2c.transport import ApiClient


class O2CClient:
    """1 つの ID で API を呼び出すクライアント。

    引数を省略した項目は、環境変数、設定ファイルの順に解決する。http を渡した場合、その後始末は
    呼び出し元が行う。
    """

    def __init__(
        self, *, http: httpx.Client | None = None, **options: Unpack[Options]
    ) -> None:
        self.config = Config(**options)
        self._owns_http = http is None
        self._http = http or httpx.Client(timeout=30)
        api = ApiClient(
            self.config.api_url,
            default_credentials(self.config, self._http).headers,
            self._http,
        )
        self.customers = services.Customers(api)
        self.sales_territories = services.SalesTerritories(api)
        self.state_provinces = services.StateProvinces(api)
        self.employees = services.Employees(api)
        self.products = services.Products(api)
        self.prices = services.Prices(api)
        self.special_offers = services.SpecialOffers(api)
        self.currency_rates = services.CurrencyRates(api)
        self.fiscal_periods = services.FiscalPeriods(api)
        self.sales_orders = services.SalesOrders(api)
        self.shipments = services.Shipments(api)
        self.sales_returns = services.SalesReturns(api)
        self.billing_runs = services.BillingRuns(api)
        self.invoices = services.Invoices(api)
        self.receipts = services.Receipts(api)
        self.open_items = services.OpenItems(api)

    def close(self) -> None:
        if self._owns_http:
            self._http.close()
