package com.awj.o2c.production;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.sales.SpecialOffer;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProductService {
  private final ProductRepository products;
  private final ProductModelRepository models;
  private final References references;

  public ProductService(
      ProductRepository products, ProductModelRepository models, References references) {
    this.products = products;
    this.models = models;
    this.references = references;
  }

  private Product find(String productNumber) {
    return products
        .findByProductNumber(productNumber)
        .orElseThrow(() -> ApiException.notFound("Product", productNumber));
  }

  public ProductResponse get(String productNumber) {
    return ProductResponse.of(find(productNumber));
  }

  public Page<ProductResponse> list(PageRequest page) {
    return products.findPage(
        Specification.unrestricted(),
        page,
        "productNumber",
        Product::getProductNumber,
        ProductResponse::of);
  }

  @Transactional
  public ProductResponse create(ProductInput in) {
    ProductInput.Model model = in.productModel();
    Product created =
        new Product(
            in,
            references.byKey(ProductSubcategory.class, in.subcategoryCode(), "subcategoryCode"),
            model == null
                ? null
                : models
                    .findByProductModelCode(model.productModelCode())
                    .orElseGet(() ->
                        new ProductModel(model.productModelCode(), model.name(), model.nameEn())),
            references.byKey(SpecialOffer.class, SpecialOffer.NO_DISCOUNT, "specialOfferCode"),
            code -> references.reference(UnitMeasure.class, code));
    return ProductResponse.of(products.saveAndFlush(created));
  }

  @Transactional
  public ProductResponse update(String productNumber, int expectedVersion, ProductPatch patch) {
    Product product = find(productNumber);
    ETags.check(expectedVersion, product, "Product");
    product.update(patch);
    return ProductResponse.of(products.saveAndFlush(product));
  }
}
