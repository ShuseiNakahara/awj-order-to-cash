package com.awj.o2c.billing;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.sales.CustomerRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.springframework.data.jpa.domain.Specification;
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

  public Page<BillingRunResponse> list(PageRequest page) {
    return billingRuns.findPageByKey(
        ResourceType.BILLING_RUN,
        Specification.unrestricted(),
        page,
        "runNumber",
        BillingRun::getRunNumber,
        BillingRunResponse::of);
  }

  public BillingRunResponse get(String runNumber) {
    return billingRuns
        .findByRunNumber(runNumber)
        .map(BillingRunResponse::of)
        .orElseThrow(() -> ApiException.notFound("Billing run", runNumber));
  }

  /** 支払条件の締日が {@code closingDate} にあたる、すべての得意先の締め処理。1 つのトランザクションで同期的に実行する。 */
  // shortcut: 請求書 895 件 (明細 約 2.9 万行) で約 17 秒かかる, クライアントのタイムアウト (30 秒) に近づいたら AIP-151 の非同期にする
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
