package com.awj.o2c.billing;

import com.awj.o2c.sales.TaxCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.math.BigDecimal;

/** 税率ごとの課税対象額と消費税額。適格請求書の記載事項である。 */
@Embeddable
public record InvoiceTaxSummary(
    @Enumerated(EnumType.STRING) @Column(name = "tax_category_code") TaxCategory taxCategory,
    BigDecimal taxRate,
    BigDecimal taxableAmount,
    BigDecimal taxAmt) {}
