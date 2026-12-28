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
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicInsert;

@Entity
@DynamicInsert
@Table(schema = "production", name = "product")
public class ProductEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "product_id")
  Long id;

  String productNumber;
  String janCode;
  String name;
  String nameEn;
  String color;
  BigDecimal standardCost;
  BigDecimal listPrice;
  String size;
  String sizeUnitMeasureCode;
  String weightUnitMeasureCode;
  BigDecimal weight;
  String unitMeasureCode;
  String taxCategoryCode;
  String productLine;

  @Column(name = "class")
  String productClass;

  String style;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_subcategory_id")
  ProductSubcategoryEntity productSubcategory;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_model_id")
  ProductModelEntity productModel;

  LocalDate sellStartDate;
  LocalDate sellEndDate;
  LocalDate discontinuedDate;

  public Long getId() {
    return id;
  }

  public String productNumber() {
    return productNumber;
  }

  public BigDecimal standardCost() {
    return standardCost;
  }

  public String unitMeasureCode() {
    return unitMeasureCode;
  }

  public String taxCategoryCode() {
    return taxCategoryCode;
  }

  public LocalDate sellStartDate() {
    return sellStartDate;
  }

  public LocalDate sellEndDate() {
    return sellEndDate;
  }
}
