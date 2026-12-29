package com.awj.o2c.sales;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.production.Product;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SpecialOfferService {
  private final SpecialOfferRepository specialOffers;
  private final References references;

  public SpecialOfferService(SpecialOfferRepository specialOffers, References references) {
    this.specialOffers = specialOffers;
    this.references = references;
  }

  private Product product(String name) {
    return references.byName(Product.class, ResourceType.PRODUCT, name, "product");
  }

  public Page<SpecialOfferResponse> list(PageRequest page) {
    return specialOffers.findPageByKey(
        ResourceType.SPECIAL_OFFER,
        Specification.unrestricted(),
        page,
        "specialOfferCode",
        SpecialOffer::getSpecialOfferCode,
        SpecialOfferResponse::of);
  }

  public SpecialOfferResponse get(String specialOfferCode) {
    return SpecialOfferResponse.of(find(specialOfferCode));
  }

  private SpecialOffer find(String specialOfferCode) {
    return references.resource(SpecialOffer.class, specialOfferCode, "Special offer");
  }

  @Transactional
  public SpecialOfferResponse create(String specialOfferId, SpecialOfferInput in) {
    SpecialOffer created =
        new SpecialOffer(
            ResourceType.newId("specialOfferId", specialOfferId),
            in,
            in.products().stream().map(this::product).toList());
    return SpecialOfferResponse.of(specialOffers.saveAndFlush(created));
  }

  @Transactional
  public SpecialOfferResponse addProduct(String specialOfferCode, String product) {
    SpecialOffer specialOffer = find(specialOfferCode);
    specialOffer.addProduct(product(product));
    return SpecialOfferResponse.of(specialOffers.saveAndFlush(specialOffer));
  }
}
