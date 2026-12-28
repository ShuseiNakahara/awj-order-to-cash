package com.awj.o2c.finance;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@Table(schema = "finance", name = "payment_term")
public class PaymentTermEntity extends AuditedEntity {

  @Id String paymentTermCode;
  String billingMethod;
  Integer closingDay;
  int paymentMonthOffset;
  Integer paymentDay;
  Integer netDays;

  public String paymentTermCode() {
    return paymentTermCode;
  }

  /** 締め請求ではなく、出荷ごとに請求する。 */
  public boolean isPerShipment() {
    return billingMethod.equals("PER_SHIPMENT");
  }

  /** 請求日に対する支払期日。31 日は月末を表す。 */
  public LocalDate dueDate(LocalDate invoiceDate) {
    if (isPerShipment()) return invoiceDate.plusDays(netDays);
    LocalDate month = invoiceDate.plusMonths(paymentMonthOffset);
    return month.withDayOfMonth(Math.min(paymentDay, month.lengthOfMonth()));
  }
}
