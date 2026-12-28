package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.production.ProductEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@IdClass(SpecialOfferProductEntity.Key.class)
@Table(schema = "sales", name = "special_offer_product")
public class SpecialOfferProductEntity extends AuditedEntity {
  public record Key(Long specialOffer, Long product) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "special_offer_id")
  SpecialOfferEntity specialOffer;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  protected SpecialOfferProductEntity() {}

  public SpecialOfferProductEntity(SpecialOfferEntity specialOffer, ProductEntity product) {
    this.specialOffer = specialOffer;
    this.product = product;
  }

  public ProductEntity product() {
    return product;
  }
}
