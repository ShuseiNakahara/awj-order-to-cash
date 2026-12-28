package com.awj.o2c.receivables;

import com.awj.o2c.sales.CustomerEntity;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ReceiptRepository extends Repository<ReceiptEntity, Long> {
  /** 行ロックを取得する。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<ReceiptEntity> findForUpdateByReceiptNumber(String receiptNumber);

  @Query("from ReceiptEntity r left join fetch r.customer where r.receiptNumber = :receiptNumber")
  Optional<ReceiptEntity> findByReceiptNumber(String receiptNumber);

  @Query(
      "from ReceiptApplicationEntity a left join fetch a.invoice where a.receipt.id in :receiptIds order by a.receipt.id, a.id")
  List<ReceiptApplicationEntity> findApplications(Collection<Long> receiptIds);

  /** 列の桁数に丸めた値を合計するため、保存済みの行をデータベースで集計する。 */
  @Query(
      """
      select coalesce(sum(a.appliedAmount), 0bd) from ReceiptApplicationEntity a
      where a.receipt.id = :receiptId and a.applicationType in :applicationTypes
      """)
  BigDecimal sumApplied(long receiptId, Collection<String> applicationTypes);

  /** 振込名義と通貨が一致する得意先。 */
  @Query(
      "select distinct c from CustomerPayerAliasEntity a join a.customer c where a.payerName = :payerName and c.currencyCode = :currencyCode")
  List<CustomerEntity> findPayers(String payerName, String currencyCode);

  @Query(
      "from CustomerEntity c where c.accountNumber = :accountNumber and c.currencyCode = :currencyCode")
  Optional<CustomerEntity> findCustomer(String accountNumber, String currencyCode);

  @Query(
      "select count(a) > 0 from ReceiptApplicationEntity a where a.reversesApplication.id = :applicationId")
  boolean isReversed(long applicationId);

  @Query(
      """
      from ReceiptEntity r left join fetch r.customer c
      where r.audit.updatedAt >= :since and (r.audit.updatedAt, r.receiptNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or c.territory.id in :territoryIds)
      order by r.audit.updatedAt, r.receiptNumber
      """)
  List<ReceiptEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      Limit limit);

  @Query(
      """
      select new com.awj.o2c.receivables.OpenInvoice(
          i.invoiceNumber, i.invoiceType, c.accountNumber, i.invoiceDate, i.dueDate, i.currencyCode, i.totalDue,
          i.totalDue - coalesce((select sum(a.appliedAmount) from ReceiptApplicationEntity a
                                    where a.invoice.id = i.id and a.appliedDate <= :asOf), 0bd))
      from InvoiceHeaderEntity i join i.customer c
      where i.status = 'ISSUED' and i.invoiceDate <= :asOf
        and (:accountNumber is null or c.accountNumber = :accountNumber)
        and (:after is null or i.invoiceNumber > :after)
        and (:unrestricted = true or c.territory.id in :territoryIds)
        and i.totalDue - coalesce((select sum(a.appliedAmount) from ReceiptApplicationEntity a
                                    where a.invoice.id = i.id and a.appliedDate <= :asOf), 0bd) <> 0
      order by i.invoiceNumber
      """)
  List<OpenInvoice> findOpenInvoices(
      LocalDate asOf,
      String accountNumber,
      String after,
      boolean unrestricted,
      Collection<Long> territoryIds,
      Limit limit);
}
