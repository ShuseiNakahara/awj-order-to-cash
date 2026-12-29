package com.awj.o2c.sales;

/** 消費税の区分。税率は、区分と日付によって {@link SalesTaxRate} で決まる。 */
public enum TaxCategory {
  STANDARD,
  REDUCED,
  EXEMPT,
  EXPORT
}
