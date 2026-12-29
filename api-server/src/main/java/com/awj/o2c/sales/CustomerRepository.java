package com.awj.o2c.sales;

import com.awj.o2c.common.PagedRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;

public interface CustomerRepository extends PagedRepository<Customer, Long> {
  Optional<Customer> findByAccountNumber(String accountNumber);

  Optional<Customer> findByAccountNumberAndCurrency(String accountNumber, Currency currency);

  /** 振込名義と通貨が一致する得意先。 */
  @Query(
      "from Customer c where :payerName member of c.payerAliases and c.currency.currencyCode = :currencyCode")
  List<Customer> findPayers(String payerName, String currencyCode);

  /** 締日が一致する、締め請求の得意先。締日の 31 は月末を表す。 */
  @Query(
      """
      select c.id from Customer c join c.paymentTerm t
      where t.billingMethod = PERIODIC and least(t.closingDay, :lastDayOfMonth) = :closingDay
      order by c.accountNumber
      """)
  List<Long> findIdsByClosingDay(int closingDay, int lastDayOfMonth);
}
