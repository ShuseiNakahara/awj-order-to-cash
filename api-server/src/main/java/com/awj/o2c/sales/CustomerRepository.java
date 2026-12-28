package com.awj.o2c.sales;

import com.awj.o2c.receivables.CustomerPayerAliasEntity;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface CustomerRepository extends Repository<CustomerEntity, Long> {
  @Query(
      """
      from CustomerEntity c join fetch c.store s join fetch c.territory join fetch c.priceList
      left join fetch c.parentCustomer left join fetch s.salesPerson sp left join fetch sp.employee
      where c.accountNumber = :accountNumber
      """)
  Optional<CustomerEntity> findByAccountNumber(String accountNumber);

  @Query(
      "from CustomerPayerAliasEntity a where a.customer.id in :customerIds order by a.customer.id, a.payerName")
  List<CustomerPayerAliasEntity> findPayerAliases(Collection<Long> customerIds);

  /** 指定された項目だけを、版数が一致する場合に更新する。 sales.customer がリソースの版数を持つため、店舗の属性だけを変更する場合や変更がない場合にも、版数を進める。 */
  @Modifying
  @Query(
      """
      update CustomerEntity c set
          c.territory.id = coalesce(:territoryId, c.territory.id),
          c.priceList.id = coalesce(:priceListId, c.priceList.id),
          c.paymentTerm.paymentTermCode = coalesce(:paymentTermCode, c.paymentTerm.paymentTermCode),
          c.creditLimitJpy = coalesce(:creditLimitJpy, c.creditLimitJpy),
          c.creditStatus = coalesce(:creditStatus, c.creditStatus),
          c.active = coalesce(:active, c.active)
      where c.accountNumber = :accountNumber and c.audit.rowVersion = :version
      """)
  int patch(
      String accountNumber,
      int version,
      Long territoryId,
      Long priceListId,
      String paymentTermCode,
      BigDecimal creditLimitJpy,
      String creditStatus,
      Boolean active);

  @Modifying
  @Query(
      """
      update StoreEntity s set s.name = coalesce(:name, s.name), s.salesPerson.id = coalesce(:salesPersonId, s.salesPerson.id)
      where s.id = (select c.store.id from CustomerEntity c where c.accountNumber = :accountNumber)
      """)
  void patchStore(String accountNumber, String name, Long salesPersonId);

  @Query(
      """
      from CustomerEntity c join fetch c.store s join fetch c.territory t join fetch c.priceList
      left join fetch c.parentCustomer left join fetch s.salesPerson sp left join fetch sp.employee
      where c.audit.updatedAt >= :since and (c.audit.updatedAt, c.accountNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or t.id in :territoryIds)
        and (:territoryCode is null or t.territoryCode = :territoryCode)
      order by c.audit.updatedAt, c.accountNumber
      """)
  List<CustomerEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      String territoryCode,
      Limit limit);
}
