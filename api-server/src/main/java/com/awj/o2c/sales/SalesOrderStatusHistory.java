package com.awj.o2c.sales;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** 受注のステータスの履歴。追加だけを行う。 */
@Entity
@SuppressWarnings("UnusedVariable") // 追加だけを行うため、値を読むのは Hibernate だけである
@Immutable
@EntityListeners(AuditingEntityListener.class)
@Table(schema = "sales")
public class SalesOrderStatusHistory {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sales_order_status_history")
  @SequenceGenerator(
      name = "sales_order_status_history",
      schema = "sales",
      sequenceName = "sales_order_status_history_sales_order_status_history_id_seq",
      allocationSize = 50)
  @Column(name = "sales_order_status_history_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_id")
  private SalesOrder salesOrder;

  @Enumerated(EnumType.STRING)
  private SalesOrderStatus fromStatus;

  @Enumerated(EnumType.STRING)
  private SalesOrderStatus toStatus;

  @CreatedDate private Instant changedAt;
  @CreatedBy private String changedBy;

  protected SalesOrderStatusHistory() {}

  SalesOrderStatusHistory(
      SalesOrder salesOrder, SalesOrderStatus fromStatus, SalesOrderStatus toStatus) {
    this.salesOrder = salesOrder;
    this.fromStatus = fromStatus;
    this.toStatus = toStatus;
  }
}
