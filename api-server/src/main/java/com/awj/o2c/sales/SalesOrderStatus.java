package com.awj.o2c.sales;

/** DRAFT から始まり、CLOSED または CANCELLED で終わる。 */
public enum SalesOrderStatus {
  DRAFT,
  CREDIT_HOLD,
  CONFIRMED,
  PARTIALLY_SHIPPED,
  SHIPPED,
  CLOSED,
  CANCELLED
}
