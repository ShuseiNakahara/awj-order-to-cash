package com.awj.o2c.production;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.MergePatch;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.sales.SpecialOffer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

@Service
@Transactional(readOnly = true)
public class ProductService {
  private static final Filter<Product> FILTER = new Filter<Product>().updateTime();

  private final ProductRepository products;
  private final ProductModelRepository models;
  private final References references;
  private final MergePatch mergePatch;

  public ProductService(
      ProductRepository products,
      ProductModelRepository models,
      References references,
      MergePatch mergePatch) {
    this.products = products;
    this.models = models;
    this.references = references;
    this.mergePatch = mergePatch;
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
        ResourceType.PRODUCT,
        FILTER.parse(page.filter()),
        page,
        "productNumber",
        Product::getProductNumber,
        ProductResponse::of);
  }

  @Transactional
  public ProductResponse create(String productId, ProductInput in) {
    ProductInput.Model model = in.productModel();
    Product created =
        new Product(
            ResourceType.newId("productId", productId),
            in,
            references.byKey(ProductSubcategory.class, in.subcategoryCode(), "subcategoryCode"),
            model == null
                ? null
                : models
                    .findByProductModelCode(model.productModelCode())
                    .orElseGet(() ->
                        new ProductModel(
                            model.productModelCode(), model.displayName(), model.displayNameEn())),
            references.byKey(SpecialOffer.class, SpecialOffer.NO_DISCOUNT, "specialOfferCode"),
            code -> references.reference(UnitMeasure.class, code));
    return ProductResponse.of(products.saveAndFlush(created));
  }

  @Transactional
  public ProductResponse update(String productNumber, int expectedVersion, ObjectNode patch) {
    Product product = find(productNumber);
    ETags.check(expectedVersion, product, "Product");
    product.update(
        mergePatch.apply(ProductResponse.of(product), patch, ProductPatch.class, "categoryCode"));
    return ProductResponse.of(products.saveAndFlush(product));
  }

  @Transactional
  public ProductResponse revisePrice(
      String productNumber, int expectedVersion, ProductPriceRevision in) {
    Product product = find(productNumber);
    ETags.check(expectedVersion, product, "Product");
    product.revisePrice(in.effectiveDate(), in.listPrice(), in.standardCost());
    return ProductResponse.of(products.saveAndFlush(product));
  }
}
