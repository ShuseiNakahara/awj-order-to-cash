"""API の応答の構造。

利用者が必要とする項目だけを定義する。契約は api/openapi.yaml である。
"""

from __future__ import annotations

from typing import NotRequired, TypedDict


class Money(TypedDict):
    currencyCode: str
    units: str
    nanos: int


class DecimalValue(TypedDict):
    value: str


class SalesTerritory(TypedDict):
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


class Product(TypedDict):
    name: str
    categoryCode: str


class Customer(TypedDict):
    name: str
    title: str


class Price(TypedDict):
    name: str
    product: str
    unitPrice: Money


class RevisePricesResponse(TypedDict):
    prices: list[Price]


class SpecialOffer(TypedDict):
    name: str
    products: list[str]


class CurrencyRate(TypedDict):
    name: str
    averageRate: DecimalValue
    endOfDayRate: DecimalValue


class BatchUpdateCurrencyRatesResponse(TypedDict):
    currencyRates: list[CurrencyRate]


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
    state: str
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
