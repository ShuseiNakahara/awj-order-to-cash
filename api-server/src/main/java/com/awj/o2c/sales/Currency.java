package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;

@Entity
@Table(schema = "sales")
public class Currency extends AuditedEntity {
  public static final String JPY = "JPY";

  @Id private String currencyCode;

  private int minorUnit;

  public String getCurrencyCode() {
    return currencyCode;
  }

  /** 取引金額を、通貨の最小単位に丸める (JPY: 0 桁、USD: 2 桁)。 */
  public BigDecimal round(BigDecimal amount) {
    return amount.setScale(minorUnit, RoundingMode.HALF_UP);
  }

  /** 消費税。1 枚の伝票につき税率ごとに 1 回だけ計算し、0 に向かって切り捨てる。日本企業で多く採用されている設定である。 */
  public BigDecimal tax(BigDecimal taxable, BigDecimal rate) {
    return taxable.multiply(rate).setScale(minorUnit, RoundingMode.DOWN);
  }
}
