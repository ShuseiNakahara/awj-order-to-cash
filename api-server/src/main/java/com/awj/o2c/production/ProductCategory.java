package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "production")
public class ProductCategory extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "product_category_id")
  private Long id;

  @NaturalId private String categoryCode;

  public Long getId() {
    return id;
  }

  public String getCategoryCode() {
    return categoryCode;
  }
}
