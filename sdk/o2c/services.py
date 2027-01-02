"""リソースごとの操作。URL のパスは、このファイルだけに書く。

引数の name はリソース名 (例: salesOrders/SO-202701-000123) である。状態を変更する操作には、
取得時の ETag を渡す。ほかの利用者が先に更新していた場合は、412 の ApiError になる。
"""

from __future__ import annotations

from collections.abc import Iterator

from o2c import types
from o2c.transport import ApiClient, Body, Resource, read, resource


class _Service:
    def __init__(self, api: ApiClient) -> None:
        self._api = api


class Customers(_Service):
    """得意先"""

    def create(
        self, customer_id: str, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.Customer]:
        r = self._api.create(
            "/customers", body, idempotency_key, customerId=customer_id
        )
        return resource(r, types.Customer)

    def get(self, name: str) -> Resource[types.Customer]:
        return self._api.get(name, types.Customer)

    def update(self, name: str, patch: Body, *, etag: str) -> Resource[types.Customer]:
        return self._api.update(name, types.Customer, patch, etag)


class SalesTerritories(_Service):
    """テリトリー"""

    def list(self) -> Iterator[types.SalesTerritory]:
        return self._api.list("salesTerritories", types.SalesTerritory)


class StateProvinces(_Service):
    """都道府県と、担当するテリトリー"""

    def list(self) -> Iterator[types.StateProvince]:
        return self._api.list("stateProvinces", types.StateProvince)

    def get(self, name: str) -> Resource[types.StateProvince]:
        return self._api.get(name, types.StateProvince)

    def update(
        self, name: str, patch: Body, *, etag: str
    ) -> Resource[types.StateProvince]:
        return self._api.update(name, types.StateProvince, patch, etag)


class Employees(_Service):
    """社員"""

    def list(self, *, filter: str | None = None) -> Iterator[types.Employee]:
        return self._api.list("employees", types.Employee, filter=filter)


class Products(_Service):
    """商品"""

    def create(
        self, product_id: str, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.Product]:
        r = self._api.create("/products", body, idempotency_key, productId=product_id)
        return resource(r, types.Product)

    def get(self, name: str) -> Resource[types.Product]:
        return self._api.get(name, types.Product)

    def update(self, name: str, patch: Body, *, etag: str) -> Resource[types.Product]:
        return self._api.update(name, types.Product, patch, etag)

    def revise_price(
        self, name: str, body: Body, *, etag: str
    ) -> Resource[types.Product]:
        return self._api.act(name, "revisePrice", types.Product, etag, body)


class Prices(_Service):
    """価格表の価格"""

    def revise(
        self, price_list: str, body: Body, *, idempotency_key: str | None = None
    ) -> types.RevisePricesResponse:
        r = self._api.create(f"/{price_list}/prices:revise", body, idempotency_key)
        return read(r, types.RevisePricesResponse)


class SpecialOffers(_Service):
    """特売"""

    def create(
        self, special_offer_id: str, body: Body, *, idempotency_key: str | None = None
    ) -> types.SpecialOffer:
        r = self._api.create(
            "/specialOffers", body, idempotency_key, specialOfferId=special_offer_id
        )
        return read(r, types.SpecialOffer)

    def add_product(
        self, name: str, body: Body, *, idempotency_key: str | None = None
    ) -> types.SpecialOffer:
        r = self._api.create(f"/{name}:addProduct", body, idempotency_key)
        return read(r, types.SpecialOffer)


class CurrencyRates(_Service):
    """為替レート"""

    def batch_update(self, body: Body) -> types.BatchUpdateCurrencyRatesResponse:
        r = self._api.request("POST", "/currencyRates:batchUpdate", json=body)
        return read(r, types.BatchUpdateCurrencyRatesResponse)


class FiscalPeriods(_Service):
    """会計期間"""

    def list(self, *, filter: str | None = None) -> Iterator[types.FiscalPeriod]:
        return self._api.list("fiscalPeriods", types.FiscalPeriod, filter=filter)

    def close(self, name: str) -> types.FiscalPeriod:
        return read(self._api.request("POST", f"/{name}:close"), types.FiscalPeriod)


class SalesOrders(_Service):
    """受注"""

    def create(
        self, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.SalesOrder]:
        r = self._api.create("/salesOrders", body, idempotency_key)
        return resource(r, types.SalesOrder)

    def get(self, name: str) -> Resource[types.SalesOrder]:
        return self._api.get(name, types.SalesOrder)

    def confirm(self, name: str, *, etag: str) -> Resource[types.SalesOrder]:
        return self._api.act(name, "confirm", types.SalesOrder, etag)

    def release_credit_hold(
        self, name: str, *, etag: str
    ) -> Resource[types.SalesOrder]:
        return self._api.act(name, "releaseCreditHold", types.SalesOrder, etag)

    def cancel(self, name: str, body: Body, *, etag: str) -> Resource[types.SalesOrder]:
        return self._api.act(name, "cancel", types.SalesOrder, etag, body)


class Shipments(_Service):
    """出荷"""

    def create(
        self, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.Shipment]:
        r = self._api.create("/shipments", body, idempotency_key)
        return resource(r, types.Shipment)

    def get(self, name: str) -> Resource[types.Shipment]:
        return self._api.get(name, types.Shipment)

    def ship(self, name: str, body: Body, *, etag: str) -> Resource[types.Shipment]:
        return self._api.act(name, "ship", types.Shipment, etag, body)

    def deliver(self, name: str, body: Body, *, etag: str) -> Resource[types.Shipment]:
        return self._api.act(name, "deliver", types.Shipment, etag, body)


class SalesReturns(_Service):
    """返品"""

    def create(
        self, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.SalesReturn]:
        r = self._api.create("/salesReturns", body, idempotency_key)
        return resource(r, types.SalesReturn)

    def get(self, name: str) -> Resource[types.SalesReturn]:
        return self._api.get(name, types.SalesReturn)

    def receive(
        self, name: str, body: Body, *, etag: str
    ) -> Resource[types.SalesReturn]:
        return self._api.act(name, "receive", types.SalesReturn, etag, body)

    def reject(self, name: str, *, etag: str) -> Resource[types.SalesReturn]:
        return self._api.act(name, "reject", types.SalesReturn, etag)


class BillingRuns(_Service):
    """請求処理"""

    def create(
        self, body: Body, *, idempotency_key: str | None = None
    ) -> types.BillingRun:
        r = self._api.create("/billingRuns", body, idempotency_key)
        return read(r, types.BillingRun)


class Invoices(_Service):
    """請求書"""

    def list(self, *, filter: str | None = None) -> Iterator[types.Invoice]:
        return self._api.list("invoices", types.Invoice, filter=filter)

    def get(self, name: str) -> types.Invoice:
        return read(self._api.request("GET", f"/{name}"), types.Invoice)


class Receipts(_Service):
    """入金"""

    def create(
        self, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.Receipt]:
        r = self._api.create("/receipts", body, idempotency_key)
        return resource(r, types.Receipt)

    def get(self, name: str) -> Resource[types.Receipt]:
        return self._api.get(name, types.Receipt)

    def identify(self, name: str, body: Body, *, etag: str) -> Resource[types.Receipt]:
        return self._api.act(name, "identify", types.Receipt, etag, body)

    def apply(
        self, name: str, body: Body, *, idempotency_key: str | None = None
    ) -> Resource[types.Receipt]:
        r = self._api.create(f"/{name}:apply", body, idempotency_key)
        return resource(r, types.Receipt)


class OpenItems(_Service):
    """未消込の請求書と赤伝"""

    def list(
        self, *, filter: str | None = None, as_of: str | None = None
    ) -> Iterator[types.OpenItem]:
        return self._api.list("openItems", types.OpenItem, filter=filter, asOf=as_of)
