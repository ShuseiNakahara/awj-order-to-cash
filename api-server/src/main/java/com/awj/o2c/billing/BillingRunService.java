package com.awj.o2c.billing;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.sales.CustomerRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BillingRunService {
  private final BillingRunRepository billingRuns;
  private final CustomerRepository customers;
  private final InvoiceService invoices;
  private final EntityManager em;

  public BillingRunService(
      BillingRunRepository billingRuns,
      CustomerRepository customers,
      InvoiceService invoices,
      EntityManager em) {
    this.billingRuns = billingRuns;
    this.customers = customers;
    this.invoices = invoices;
    this.em = em;
  }

  public BillingRunResponse get(String runNumber) {
    return billingRuns
        .findByRunNumber(runNumber)
        .map(BillingRunResponse::of)
        .orElseThrow(() -> ApiException.notFound("Billing run", runNumber));
  }

  /**
   * 支払条件の締日が {@code closingDate} にあたる、すべての得意先の締め処理。この版では 1 つのトランザクションで同期的に実行する。
   * 非同期での実行に変わってもクライアントが対応できるように、API は 202 を返す。
   */
  @Transactional
  public BillingRunResponse run(LocalDate closingDate) {
    billingRuns.lockExclusively();
    Long runId =
        billingRuns.saveAndFlush(new BillingRun(closingDate, billingRuns.nextNumber())).getId();
    int count = 0;
    for (Long customerId :
        customers.findIdsByClosingDay(closingDate.getDayOfMonth(), closingDate.lengthOfMonth())) {
      count +=
          invoices.invoicePeriod(
              customers.getReferenceById(customerId), billingRuns.getReferenceById(runId));
      // 得意先が多い場合に、管理対象のエンティティが増え続けないようにする
      em.flush();
      em.clear();
    }
    BillingRun run = billingRuns.getReferenceById(runId);
    run.complete(count);
    return BillingRunResponse.of(billingRuns.saveAndFlush(run));
  }
}
