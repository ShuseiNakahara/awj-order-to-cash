package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(schema = "sales", name = "special_offer")
public class SpecialOfferEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "special_offer_id")
  Long id;

  String specialOfferCode;
  String description;
  BigDecimal discountPct;
  String type;
  String category;
  LocalDate startDate;
  LocalDate endDate;
  int minQty;
  Integer maxQty;

  @OneToMany(mappedBy = "specialOffer")
  List<SpecialOfferProductEntity> products = new ArrayList<>();

  public String specialOfferCode() {
    return specialOfferCode;
  }

  public BigDecimal discountPct() {
    return discountPct;
  }
}
