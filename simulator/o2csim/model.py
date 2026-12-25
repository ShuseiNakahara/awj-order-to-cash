"""Shapes of the JSON the simulator reads: API responses and its own state file.

API types list only the fields the simulator uses; the contract is api/openapi.yaml.
Nothing validates the responses at run time: the API's contract tests do that.
"""

from __future__ import annotations

from typing import Any, NotRequired, TypedDict

# ------------------------------------------------------------ API responses


class TokenResponse(TypedDict):
    access_token: str
    expires_in: NotRequired[int]


class Page(TypedDict):
    nextCursor: NotRequired[str | None]


class Territory(TypedDict):
    territoryCode: str


class StateProvince(TypedDict):
    stateProvinceKey: str
    territoryCode: str


class Employee(TypedDict):
    employeeNumber: str
    territoryCode: NotRequired[str | None]
    currentFlag: bool


class FiscalPeriod(TypedDict):
    fiscalYear: int
    fiscalPeriod: int
    endDate: str
    status: str


class ProductDoc(TypedDict):
    categoryCode: str


class CustomerDoc(TypedDict):
    name: str


class SalesOrderLine(TypedDict):
    lineNumber: int
    orderQty: str
    shippedQty: str
    cancelledQty: str
    locationCode: str


class SalesOrder(TypedDict):
    salesOrderNumber: str
    accountNumber: str
    orderDate: str
    status: str
    currencyCode: str
    totalDue: str
    exchangeRateToJpy: str
    lines: list[SalesOrderLine]


class ShipmentLine(TypedDict):
    lineNumber: int
    quantity: str


class Shipment(TypedDict):
    shipmentNumber: str
    status: str
    invoiceNumber: NotRequired[str | None]
    lines: list[ShipmentLine]


class SalesReturn(TypedDict):
    returnNumber: str
    accountNumber: str
    creditMemoNumber: NotRequired[str | None]


class BillingRun(TypedDict):
    runNumber: str
    startedAt: str


class Invoice(TypedDict):
    invoiceNumber: str
    invoiceType: str
    accountNumber: str
    billingRunNumber: NotRequired[str | None]
    invoiceDate: str
    dueDate: str
    totalDue: str


class Receipt(TypedDict):
    receiptNumber: str
    accountNumber: NotRequired[str | None]
    currencyCode: str
    unappliedAmount: str


class OpenItem(TypedDict):
    invoiceNumber: str
    invoiceType: str
    dueDate: str
    openAmount: str


# ------------------------------------------------------------ simulation state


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
    cms: list[list[str]]  # [credit memo number, amount]
    price_off: bool


class Product(TypedDict):
    family: str
    category: str
    list: int
    start: str
    end: str | None
    demand: float


class Payment(TypedDict):
    items: list[list[str]]  # [invoice number, amount]


class State(TypedDict):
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
    queue: list[list[Any]]  # [when, sequence, kind, payload], a heap
    holds: list[list[str]]  # [order, customer, held since]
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
