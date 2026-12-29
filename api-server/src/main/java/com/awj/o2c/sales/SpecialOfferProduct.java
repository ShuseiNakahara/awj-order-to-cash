package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.production.Product;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@IdClass(SpecialOfferProduct.Key.class)
@Table(schema = "sales")
public class SpecialOfferProduct extends AuditedEntity {
  public record Key(Long specialOffer, Long product) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "special_offer_id")
  private SpecialOffer specialOffer;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  protected SpecialOfferProduct() {}

  public SpecialOfferProduct(SpecialOffer specialOffer, Product product) {
    this.specialOffer = specialOffer;
    this.product = product;
  }

  public Product getProduct() {
    return product;
  }
}
