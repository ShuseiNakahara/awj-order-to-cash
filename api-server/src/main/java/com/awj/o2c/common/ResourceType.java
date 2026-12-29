package com.awj.o2c.common;

/**
 * リソースの種類。リソース名は「コレクション名/ID」であり、URL のうちサーバーの URL より後の部分と同じである (例: customers/C000001)。ID
 * には業務キーを使用する。
 */
public enum ResourceType {
  BILLING_RUN("billingRuns"),
  CURRENCY_RATE("currencyRates"),
  CUSTOMER("customers"),
  EMPLOYEE("employees"),
  FISCAL_PERIOD("fiscalPeriods"),
  INVOICE("invoices"),
  LOCATION("locations"),
  OPEN_ITEM("openItems"),
  /** 価格表の子リソース。 */
  PRICE("prices"),
  PRICE_LIST("priceLists"),
  PRODUCT("products"),
  RECEIPT("receipts"),
  SALES_ORDER("salesOrders"),
  SALES_RETURN("salesReturns"),
  SALES_TERRITORY("salesTerritories"),
  SHIPMENT("shipments"),
  SHIP_METHOD("shipMethods"),
  SPECIAL_OFFER("specialOffers"),
  STATE_PROVINCE("stateProvinces");

  private final String collection;

  ResourceType(String collection) {
    this.collection = collection;
  }

  /** コレクション名。一覧の応答では、項目の名前にも使用する。 */
  public String collection() {
    return collection;
  }

  /** リソース名を作る。参照先がなく ID が null の場合は null を返す。 */
  public String nameOf(String id) {
    return id == null ? null : collection + "/" + id;
  }

  /** 要求で指定されたリソース名から ID を取り出す。指定がない場合は null を返す。 */
  public String idOf(String name, String field) {
    if (name == null) return null;
    String prefix = collection + "/";
    if (!name.startsWith(prefix) || name.length() == prefix.length()) {
      throw ApiException.badRequest(field + " must be a resource name '" + prefix + "...'");
    }
    return name.substring(prefix.length());
  }

  /** 作成時に利用者が指定した ID の形式を検査する。 */
  public static String newId(String parameter, String id) {
    if (!id.matches("[A-Z][A-Z0-9_-]{0,61}[A-Z0-9]")) {
      throw ApiException.badRequest(parameter + " must match ^[A-Z][A-Z0-9_-]{0,61}[A-Z0-9]$");
    }
    return id;
  }
}
