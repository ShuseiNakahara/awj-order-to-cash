package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

/** 色違いとサイズ違いの商品が共有するモデル。 */
@Entity
@Table(schema = "production")
public class ProductModel extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_model")
  @SequenceGenerator(
      name = "product_model",
      schema = "production",
      sequenceName = "product_model_product_model_id_seq",
      allocationSize = 50)
  @Column(name = "product_model_id")
  private Long id;

  @NaturalId private String productModelCode;
  private String name;
  private String nameEn;

  protected ProductModel() {}

  public ProductModel(String productModelCode, String name, String nameEn) {
    this.productModelCode = productModelCode;
    this.name = name;
    this.nameEn = nameEn;
  }

  public Long getId() {
    return id;
  }

  public String getProductModelCode() {
    return productModelCode;
  }

  public String getName() {
    return name;
  }

  public String getNameEn() {
    return nameEn;
  }
}
