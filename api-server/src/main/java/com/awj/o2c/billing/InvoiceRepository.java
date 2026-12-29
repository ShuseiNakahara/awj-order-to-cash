package com.awj.o2c.billing;

import com.awj.o2c.common.PagedRepository;
import com.awj.o2c.sales.Customer;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends PagedRepository<Invoice, Long> {
  Optional<Invoice> findByInvoiceNumber(String invoiceNumber);

  /** 請求書の行をロックする。請求残を同時に読まないように、消込の前にロックする。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Invoice> findWithLockByInvoiceNumber(String invoiceNumber);

  /** 締め請求の、直前の請求書。 */
  @Query(
      """
      from Invoice i where i.customer = :customer and i.invoiceType = INVOICE and i.billingRun is not null
        and i.status = ISSUED order by i.billingPeriodEnd desc limit 1
      """)
  Optional<Invoice> findLastPeriodicInvoice(Customer customer);

  /** 直前の締め処理の締日。赤伝だけを発行した締め処理も含む。 */
  @Query(
      """
      select max(i.billingPeriodEnd) from Invoice i
      where i.customer = :customer and i.billingRun is not null and i.status = ISSUED
      """)
  Optional<LocalDate> findLastPeriodEnd(Customer customer);

  /** 期間内 (after は含まず、to は含む) に請求書へ消し込んだ入金額。 */
  @Query(
      """
      select coalesce(sum(a.appliedAmount), 0bd) from ReceiptApplication a
      where a.invoice.customer = :customer and a.applicationType = INVOICE
        and a.appliedDate > :after and a.appliedDate <= :to
      """)
  BigDecimal sumReceived(Customer customer, LocalDate after, LocalDate to);

  @Query(value = "SELECT NEXTVAL('billing.invoice_number_seq')", nativeQuery = true)
  long nextNumber();
}
