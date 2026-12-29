package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "production")
public class UnitMeasure extends AuditedEntity {
  @Id private String unitMeasureCode;

  public String getUnitMeasureCode() {
    return unitMeasureCode;
  }

  /** 単位がない場合は null を返す。 */
  static String codeOf(UnitMeasure unit) {
    return unit == null ? null : unit.getUnitMeasureCode();
  }
}
