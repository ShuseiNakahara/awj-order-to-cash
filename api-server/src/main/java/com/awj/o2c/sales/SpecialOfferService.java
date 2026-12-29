package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.References;
import com.awj.o2c.production.Product;
import java.util.List;
import org.springframework.data.domain.Sort;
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

  private List<Product> products(List<String> productNumbers) {
    return productNumbers.stream()
        .map(number -> references.byKey(Product.class, number, "productNumber"))
        .toList();
  }

  public List<SpecialOfferResponse> list() {
    return specialOffers.findAll(Sort.by("startDate", "specialOfferCode")).stream()
        .map(SpecialOfferResponse::of)
        .toList();
  }

  @Transactional
  public SpecialOfferResponse create(SpecialOfferInput in) {
    SpecialOffer created = new SpecialOffer(in, products(in.productNumbers()));
    return SpecialOfferResponse.of(specialOffers.saveAndFlush(created));
  }

  @Transactional
  public SpecialOfferResponse addProducts(String code, List<String> productNumbers) {
    SpecialOffer specialOffer =
        specialOffers
            .findBySpecialOfferCode(code)
            .orElseThrow(() -> ApiException.notFound("Special offer", code));
    specialOffer.addProducts(products(productNumbers));
    return SpecialOfferResponse.of(specialOffers.saveAndFlush(specialOffer));
  }
}
