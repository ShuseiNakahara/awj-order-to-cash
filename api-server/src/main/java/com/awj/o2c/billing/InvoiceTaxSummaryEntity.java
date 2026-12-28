package com.awj.o2c.billing;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;

@Entity
@IdClass(InvoiceTaxSummaryEntity.Key.class)
@Immutable
@Table(schema = "billing", name = "invoice_tax_summary")
public class InvoiceTaxSummaryEntity extends AuditedEntity {
  public record Key(Long invoice, String taxCategoryCode, BigDecimal taxRate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invoice_id")
  InvoiceHeaderEntity invoice;

  @Id String taxCategoryCode;
  @Id BigDecimal taxRate;
  BigDecimal taxableAmount;
  BigDecimal taxAmt;
}
