package com.awj.o2c.finance;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/** 支払条件。日付の 31 は月末を表す。 */
@Entity
@Table(schema = "finance")
public class PaymentTerm extends AuditedEntity {
  @Id private String paymentTermCode;

  @Enumerated(EnumType.STRING)
  private BillingMethod billingMethod;

  private Integer closingDay;
  private int paymentMonthOffset;
  private Integer paymentDay;
  private Integer netDays;

  public String getPaymentTermCode() {
    return paymentTermCode;
  }

  /** 締め請求ではなく、出荷ごとに請求する。 */
  public boolean isPerShipment() {
    return billingMethod == BillingMethod.PER_SHIPMENT;
  }

  /** 請求日に対する支払期日。 */
  public LocalDate dueDate(LocalDate invoiceDate) {
    if (isPerShipment()) return invoiceDate.plusDays(netDays);
    LocalDate month = invoiceDate.plusMonths(paymentMonthOffset);
    return month.withDayOfMonth(Math.min(paymentDay, month.lengthOfMonth()));
  }

  public Integer getClosingDay() {
    return closingDay;
  }
}
