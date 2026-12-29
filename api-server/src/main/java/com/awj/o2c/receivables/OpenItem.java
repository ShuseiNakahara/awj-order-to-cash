package com.awj.o2c.receivables;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceType;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.data.jpa.domain.Specification;

/** 基準日の時点で消し込まれていない残高がある請求書または赤伝。 */
public record OpenItem(
    String name,
    String invoice,
    InvoiceType invoiceType,
    String customer,
    LocalDate invoiceDate,
    LocalDate dueDate,
    Money totalDue,
    Money openAmount,
    int pastDueDays) {

  static OpenItem of(Invoice i, LocalDate asOf) {
    String currencyCode = i.getCurrency().getCurrencyCode();
    return new OpenItem(
        ResourceType.OPEN_ITEM.nameOf(i.getInvoiceNumber()),
        ResourceType.INVOICE.nameOf(i.getInvoiceNumber()),
        i.getInvoiceType(),
        ResourceType.CUSTOMER.nameOf(i.getCustomer().getAccountNumber()),
        i.getInvoiceDate(),
        i.getDueDate(),
        Money.of(i.getTotals().totalDue(), currencyCode),
        Money.of(i.getOpenAmountOn(asOf), currencyCode),
        (int) Math.max(0, ChronoUnit.DAYS.between(i.getDueDate(), asOf)));
  }

  /** 残高がある請求書だけに絞り込む条件。 */
  static Specification<Invoice> openOn(LocalDate asOf) {
    return (invoice, query, cb) -> {
      Subquery<BigDecimal> applied = query.subquery(BigDecimal.class);
      Root<ReceiptApplication> a = applied.from(ReceiptApplication.class);
      applied
          .select(cb.coalesce(cb.sum(a.<BigDecimal>get("appliedAmount")), BigDecimal.ZERO))
          .where(
              cb.equal(a.get("invoice"), invoice),
              cb.lessThanOrEqualTo(a.<LocalDate>get("appliedDate"), asOf));
      return cb.notEqual(invoice.get("totals").get("totalDue"), applied);
    };
  }
}
