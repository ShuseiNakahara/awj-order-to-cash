package com.awj.o2c.receivables;

import com.awj.o2c.sales.CustomerEntity;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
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
}
