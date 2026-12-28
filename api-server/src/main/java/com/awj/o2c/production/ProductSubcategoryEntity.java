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

@Entity
@Table(schema = "production", name = "product_subcategory")
public class ProductSubcategoryEntity extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "product_subcategory_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_category_id")
  ProductCategoryEntity productCategory;

  String subcategoryCode;

  public ProductCategoryEntity productCategory() {
    return productCategory;
  }

  public String subcategoryCode() {
    return subcategoryCode;
  }
}
