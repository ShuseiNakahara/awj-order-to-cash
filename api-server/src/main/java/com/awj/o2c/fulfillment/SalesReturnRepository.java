package com.awj.o2c.fulfillment;

import com.awj.o2c.common.PagedRepository;
import com.awj.o2c.sales.Customer;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;

public interface SalesReturnRepository extends PagedRepository<SalesReturn, Long> {
  Optional<SalesReturn> findByReturnNumber(String returnNumber);

  /** 締日までに受け取り、まだ赤伝を発行していない返品。赤伝に必要な関連も、同時に読み込む。 */
  @EntityGraph(
      attributePaths = {
        "lines.shipmentDetail.shipment",
        "lines.shipmentDetail.salesOrderDetail",
        "lines.shipmentDetail.product"
      })
  List<SalesReturn> findByCustomerAndStatusAndReceivedDateLessThanEqual(
      Customer customer, SalesReturnStatus status, LocalDate closingDate);

  @Query(value = "SELECT NEXTVAL('fulfillment.sales_return_number_seq')", nativeQuery = true)
  long nextNumber();
}
