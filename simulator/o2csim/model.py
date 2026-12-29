"""シミュレータが読み取る JSON の構造: API のレスポンスと、シミュレータ自身の状態ファイル。

API の型には、シミュレータが使用する項目だけを定義する。契約は api/openapi.yaml である。
実行時にはレスポンスを検証しない。検証は API の契約テストで行う。
"""

from __future__ import annotations

from typing import Any, NotRequired, TypedDict

# --------------------------------------------------------- API のレスポンス


class TokenResponse(TypedDict):
    access_token: str
    expires_in: NotRequired[int]


class Money(TypedDict):
    currencyCode: str
    units: str
    nanos: int


class DecimalValue(TypedDict):
    value: str


class Page(TypedDict):
    nextPageToken: NotRequired[str]


class Territory(TypedDict):
    name: str


class StateProvince(TypedDict):
    name: str
    salesTerritory: str


class Employee(TypedDict):
    name: str
    salesTerritory: NotRequired[str]
    active: bool


class FiscalPeriod(TypedDict):
    name: str
    lastDate: str
    state: str


class ProductDoc(TypedDict):
    categoryCode: str


class CustomerDoc(TypedDict):
    title: str


class SalesOrderLine(TypedDict):
    lineNumber: int
    quantity: DecimalValue
    shippedQuantity: DecimalValue
    cancelledQuantity: DecimalValue
    location: str


class SalesOrder(TypedDict):
    name: str
    customer: str
    orderDate: str
    state: str
    totalDue: Money
    jpyExchangeRate: DecimalValue
    lines: list[SalesOrderLine]


class ShipmentLine(TypedDict):
    lineNumber: int
    quantity: DecimalValue


class Shipment(TypedDict):
    name: str
    state: str
    invoice: NotRequired[str]
    lines: list[ShipmentLine]


class SalesReturn(TypedDict):
    name: str
    customer: str
    creditMemoInvoice: NotRequired[str]


class BillingRun(TypedDict):
    name: str
    startTime: str


class Invoice(TypedDict):
    name: str
    invoiceType: str
    customer: str
    billingRun: NotRequired[str]
    invoiceDate: str
    dueDate: str
    totalDue: Money


class Receipt(TypedDict):
    name: str
    customer: NotRequired[str]
    unappliedAmount: Money


class OpenItem(TypedDict):
    invoice: str
    invoiceType: str
    dueDate: str
    openAmount: Money


# ------------------------------------------------------ シミュレーションの状態


class PayProfile(TypedDict):
    late: bool
    late_days: int
    chronic: bool
    fee: bool
    prev_bday: bool
    mismatch: float
    electronic: bool


class Customer(TypedDict):
    name: str
    legal_form: str | None
    segment: str
    territory: str
    state: str
    sales_person: str | None
    term: str
    currency: str
    channel: str
    ship_to: list[str]
    payer: str
    rate: float
    size: float
    limit: int
    active: bool
    wind_down: str | None
    ready: str
    pay: PayProfile
    sales: dict[str, int]
    cms: list[list[str]]  # [赤伝のリソース名, 金額]
    price_off: bool


class Product(TypedDict):
    family: str
    category: str
    list: int
    start: str
    end: str | None
    demand: float


class Payment(TypedDict):
    items: list[list[str]]  # [請求書のリソース名, 金額]


class State(TypedDict):
    """ID を持つ項目は、得意先と商品のキーを除き、リソース名 (例: salesOrders/SO-1) で保存する。"""

    run_id: str
    seed: int
    scale: float
    start: str
    day: str
    built_day: str | None
    seq: int
    customers: dict[str, Customer]
    products: dict[str, Product]
    families: dict[str, list[str]]
    employees: dict[str, list[str]]
    province_territory: dict[str, str]
    queue: list[list[Any]]  # [日時, 連番, 種類, データ] のヒープ
    holds: list[list[str]]  # [受注, 得意先, 保留の開始日時]
    payments: dict[str, Payment]
    usd: float
    next_customer: int
    next_launch: int
    next_retire: int
    next_jan: NotRequired[int]
    pending_list: NotRequired[dict[str, int]]
    realign_index: int
    used_names: list[str]
    totals: dict[str, int]
