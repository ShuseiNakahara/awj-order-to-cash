package com.awj.o2c.sales;

import java.math.BigDecimal;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** 与信の使用額。伝票をすべて読み込まないように、データベースで集計する。 */
public interface CreditExposureRepository extends Repository<Customer, Long> {
  /** 与信の使用額 (JPY、税込) = 売掛金の残高 + 出荷済みで未請求の金額 + 受注残。 */
  default BigDecimal exposureJpy(Customer customer) {
    return sumReceivables(customer).add(sumUninvoiced(customer)).add(sumBacklog(customer));
  }

  @Query(
      """
      select coalesce(sum((i.totals.totalDue - coalesce((select sum(a.appliedAmount) from ReceiptApplication a
                                                         where a.invoice = i), 0bd))
                          * i.transactionCurrency.exchangeRateToJpy), 0bd)
      from Invoice i where i.customer = :customer and i.status = ISSUED
      """)
  BigDecimal sumReceivables(Customer customer);

  /** 税率は、請求書と同じく出荷日の値を使用する。 */
  @Query(
      """
      select coalesce(sum(d.quantity * l.unitPrice * (1 - l.unitPriceDiscount) * (1 + r.taxRate)
                          * o.transactionCurrency.exchangeRateToJpy), 0bd)
      from ShipmentDetail d join d.shipment s join d.salesOrderDetail l join l.salesOrder o
      join SalesTaxRate r on r.taxCategory = l.taxCategory and r.startDate <= s.shipDate
        and (r.endDate is null or r.endDate >= s.shipDate)
      where o.customer = :customer and s.status in (SHIPPED, DELIVERED)
        and not exists (select 1 from InvoiceDetail i where i.shipmentDetail = d and i.invoice.status <> VOID)
      """)
  BigDecimal sumUninvoiced(Customer customer);

  @Query(
      """
      select coalesce(sum((l.orderQty - l.shippedQty - l.cancelledQty) * l.unitPrice * (1 - l.unitPriceDiscount)
                          * (1 + l.taxRate) * o.transactionCurrency.exchangeRateToJpy), 0bd)
      from SalesOrderDetail l join l.salesOrder o
      where o.customer = :customer and o.status in (CONFIRMED, PARTIALLY_SHIPPED) and l.lineStatus <> CANCELLED
      """)
  BigDecimal sumBacklog(Customer customer);
}
