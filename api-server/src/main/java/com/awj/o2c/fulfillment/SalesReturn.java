package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.sales.Customer;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "fulfillment", name = "sales_return_header")
public class SalesReturn extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sales_return")
  @SequenceGenerator(
      name = "sales_return",
      schema = "fulfillment",
      sequenceName = "sales_return_header_sales_return_id_seq",
      allocationSize = 50)
  @Column(name = "sales_return_id")
  private Long id;

  @NaturalId private String returnNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  private Customer customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_id")
  private Shipment shipment;

  @Enumerated(EnumType.STRING)
  @Column(name = "reason_code")
  private ReturnReason reason;

  @Enumerated(EnumType.STRING)
  private SalesReturnStatus status = SalesReturnStatus.REQUESTED;

  private LocalDate requestedDate;
  private LocalDate receivedDate;

  @OneToMany(mappedBy = "salesReturn", cascade = CascadeType.PERSIST)
  @OrderBy("lineNumber")
  private List<SalesReturnDetail> lines = new ArrayList<>();

  protected SalesReturn() {}

  public SalesReturn(
      String returnNumber, Shipment shipment, ReturnReason reason, LocalDate requestedDate) {
    this.returnNumber = returnNumber;
    this.shipment = shipment;
    this.customer = shipment.getSalesOrder().getCustomer();
    this.reason = reason;
    this.requestedDate = requestedDate;
    raise(new SalesReturnEvent.SalesReturnRequested(this));
  }

  public void addLine(ShipmentDetail shipmentLine, BigDecimal quantity) {
    BigDecimal returnable = shipmentLine.getReturnableQty();
    if (quantity.compareTo(returnable) > 0) {
      throw ApiException.unprocessable(
          "over-return",
          "Line "
              + shipmentLine.getLineNumber()
              + ": only "
              + returnable.stripTrailingZeros().toPlainString()
              + " can be returned");
    }
    lines.add(new SalesReturnDetail(this, lines.size() + 1, shipmentLine, quantity));
  }

  public void receive(LocalDate date, Disposition disposition) {
    assertRequested();
    if (date.isBefore(requestedDate)) {
      throw ApiException.unprocessable("dates", "receivedDate is before requestedDate");
    }
    status = SalesReturnStatus.RECEIVED;
    receivedDate = date;
    lines.forEach(l -> l.setDisposition(disposition));
    raise(new SalesReturnEvent.SalesReturnReceived(this));
  }

  public void reject() {
    assertRequested();
    status = SalesReturnStatus.REJECTED;
    raise(new SalesReturnEvent.SalesReturnRejected(this));
  }

  /** 赤伝を発行し、処理を終える。 */
  public void close() {
    status = SalesReturnStatus.CLOSED;
  }

  private void assertRequested() {
    if (status != SalesReturnStatus.REQUESTED)
      throw ApiException.invalidState("Return is " + status);
  }

  public boolean isRejected() {
    return status == SalesReturnStatus.REJECTED;
  }

  /** 赤伝の番号。まだ発行していない場合は null を返す。 */
  public String getCreditMemoNumber() {
    return lines.stream()
        .flatMap(l -> l.getCreditMemo().stream())
        .map(Invoice::getInvoiceNumber)
        .min(Comparator.naturalOrder())
        .orElse(null);
  }

  public Long getId() {
    return id;
  }

  public String getReturnNumber() {
    return returnNumber;
  }

  public Customer getCustomer() {
    return customer;
  }

  public Shipment getShipment() {
    return shipment;
  }

  public ReturnReason getReason() {
    return reason;
  }

  public SalesReturnStatus getStatus() {
    return status;
  }

  public LocalDate getRequestedDate() {
    return requestedDate;
  }

  public LocalDate getReceivedDate() {
    return receivedDate;
  }

  public List<SalesReturnDetail> getLines() {
    return lines;
  }
}
