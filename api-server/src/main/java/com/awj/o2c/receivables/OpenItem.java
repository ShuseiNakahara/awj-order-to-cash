package com.awj.o2c.receivables;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceType;
import com.awj.o2c.common.Decimals;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.data.jpa.domain.Specification;

/** 基準日の時点で消し込まれていない残高がある請求書または赤伝。 */
public record OpenItem(
    String invoiceNumber,
    InvoiceType invoiceType,
    String accountNumber,
    LocalDate invoiceDate,
    LocalDate dueDate,
    String currencyCode,
    String totalDue,
    String openAmount,
    int daysPastDue) {

  static OpenItem of(Invoice i, LocalDate asOf) {
    return new OpenItem(
        i.getInvoiceNumber(),
        i.getInvoiceType(),
        i.getCustomer().getAccountNumber(),
        i.getInvoiceDate(),
        i.getDueDate(),
        i.getCurrency().getCurrencyCode(),
        Decimals.str(i.getTotals().totalDue()),
        Decimals.str(i.getOpenAmountOn(asOf)),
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
