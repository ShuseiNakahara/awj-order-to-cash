package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "production")
public class ProductSubcategory extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "product_subcategory_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_category_id")
  private ProductCategory productCategory;

  @NaturalId private String subcategoryCode;

  public Long getId() {
    return id;
  }

  public ProductCategory getProductCategory() {
    return productCategory;
  }

  public String getSubcategoryCode() {
    return subcategoryCode;
  }
}
