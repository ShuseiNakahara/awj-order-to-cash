"""SDK の入口。"""

from __future__ import annotations

import httpx

from o2c import services
from o2c.config import Config
from o2c.credentials import default_credentials
from o2c.transport import ApiClient


class O2CClient:
    """1 つの ID で API を呼び出すクライアント。

    引数を省略した項目は、環境変数、設定ファイルの順に解決する。http を渡した場合、その後始末は
    呼び出し元が行う。
    """

    def __init__(
        self,
        *,
        api_url: str | None = None,
        discovery_url: str | None = None,
        token: str | None = None,
        client_id: str | None = None,
        client_secret: str | None = None,
        scopes: str | None = None,
        auth_type: str | None = None,
        profile: str | None = None,
        config_file: str | None = None,
        http: httpx.Client | None = None,
    ) -> None:
        self.config = Config(
            api_url=api_url,
            discovery_url=discovery_url,
            token=token,
            client_id=client_id,
            client_secret=client_secret,
            scopes=scopes,
            auth_type=auth_type,
            profile=profile,
            config_file=config_file,
        )
        self._owns_http = http is None
        self._http = http or httpx.Client(timeout=30)
        api = ApiClient(
            self.config.api_url,
            default_credentials(self.config, self._http),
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
