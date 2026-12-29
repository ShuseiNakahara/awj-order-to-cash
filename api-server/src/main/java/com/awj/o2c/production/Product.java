package com.awj.o2c.production;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.EffectivePeriod;
import com.awj.o2c.sales.SpecialOffer;
import com.awj.o2c.sales.SpecialOfferProduct;
import com.awj.o2c.sales.TaxCategory;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "production")
public class Product extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product")
  @SequenceGenerator(
      name = "product",
      schema = "production",
      sequenceName = "product_product_id_seq",
      allocationSize = 50)
  @Column(name = "product_id")
  private Long id;

  @NaturalId private String productNumber;

  private String janCode;

  private String name;
  private String nameEn;
  private String color;
  private BigDecimal standardCost;
  private BigDecimal listPrice;
  private String size;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "size_unit_measure_code")
  private UnitMeasure sizeUnitMeasure;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "weight_unit_measure_code")
  private UnitMeasure weightUnitMeasure;

  private BigDecimal weight;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "unit_measure_code")
  private UnitMeasure unitMeasure;

  @Enumerated(EnumType.STRING)
  @Column(name = "tax_category_code")
  private TaxCategory taxCategory;

  private String productLine;

  @Column(name = "class")
  private String productClass;

  private String style;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_subcategory_id")
  private ProductSubcategory productSubcategory;

  @ManyToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST)
  @JoinColumn(name = "product_model_id")
  private ProductModel productModel;

  private LocalDate sellStartDate;
  private LocalDate sellEndDate;
  private LocalDate discontinuedDate;

  @OneToMany(mappedBy = "product", cascade = CascadeType.PERSIST)
  @OrderBy("startDate")
  private List<ProductCostHistory> costHistory = new ArrayList<>();

  @OneToMany(mappedBy = "product", cascade = CascadeType.PERSIST)
  @OrderBy("startDate")
  private List<ProductListPriceHistory> listPriceHistory = new ArrayList<>();

  @OneToMany(mappedBy = "product", cascade = CascadeType.PERSIST)
  private List<SpecialOfferProduct> specialOffers = new ArrayList<>();

  protected Product() {}

  /**
   * @param noDiscount 特売を適用しない受注明細が参照する特売。すべての商品が属する
   */
  public Product(
      ProductInput in,
      ProductSubcategory subcategory,
      ProductModel model,
      SpecialOffer noDiscount,
      Function<String, UnitMeasure> units) {
    productNumber = in.productNumber();
    janCode = in.janCode();
    name = in.name();
    nameEn = in.nameEn();
    productSubcategory = subcategory;
    productModel = model;
    productLine = in.productLine();
    productClass = in.productClass();
    style = in.style();
    color = in.color();
    size = in.size();
    sizeUnitMeasure = units.apply(in.sizeUnitMeasureCode());
    weight = Decimals.quantity(Decimals.parse("weight", in.weight()));
    weightUnitMeasure = units.apply(in.weightUnitMeasureCode());
    unitMeasure = units.apply(in.unitMeasureCode());
    taxCategory = TaxCategory.valueOf(in.taxCategoryCode());
    sellStartDate = in.sellStartDate();
    changeStandardCost(Decimals.required("standardCost", in.standardCost()), sellStartDate);
    changeListPrice(Decimals.required("listPrice", in.listPrice()), sellStartDate);
    specialOffers.add(new SpecialOfferProduct(noDiscount, this));
    raise(new ProductEvent.ProductCreated(this));
  }

  /** 指定された項目だけを変更する。 */
  public void update(ProductPatch patch) {
    BigDecimal cost = Decimals.parse("standardCost", patch.standardCost());
    BigDecimal price = Decimals.parse("listPrice", patch.listPrice());
    if ((cost != null || price != null) && patch.effectiveDate() == null) {
      throw ApiException.badRequest("effectiveDate is required with standardCost or listPrice");
    }
    if (patch.name() != null) name = patch.name();
    if (patch.sellEndDate() != null) sellEndDate = patch.sellEndDate();
    if (patch.discontinuedDate() != null) discontinuedDate = patch.discontinuedDate();
    if (cost != null) changeStandardCost(cost, patch.effectiveDate());
    if (price != null) changeListPrice(price, patch.effectiveDate());
    touch();
    raise(new ProductEvent.ProductUpdated(this));
  }

  private void changeStandardCost(BigDecimal cost, LocalDate from) {
    standardCost = Decimals.amount(cost);
    ProductCostHistory latest = costHistory.isEmpty() ? null : costHistory.getLast();
    ProductCostHistory current =
        EffectivePeriod.succeed(
            latest,
            from,
            standardCost,
            "value already exists in product_cost_history",
            () -> new ProductCostHistory(this, from));
    if (!costHistory.contains(current)) costHistory.add(current);
  }

  private void changeListPrice(BigDecimal price, LocalDate from) {
    listPrice = Decimals.yen(price);
    ProductListPriceHistory latest = listPriceHistory.isEmpty() ? null : listPriceHistory.getLast();
    ProductListPriceHistory current =
        EffectivePeriod.succeed(
            latest,
            from,
            listPrice,
            "value already exists in product_list_price_history",
            () -> new ProductListPriceHistory(this, from));
    if (!listPriceHistory.contains(current)) listPriceHistory.add(current);
  }

  /** 指定日の標準原価。履歴がない場合は現在の値を返す。 */
  public BigDecimal standardCostOn(LocalDate date) {
    return costHistory.stream()
        .filter(h -> h.covers(date))
        .map(ProductCostHistory::getStandardCost)
        .findFirst()
        .orElse(standardCost);
  }

  public boolean isSellableOn(LocalDate date) {
    return !date.isBefore(sellStartDate) && (sellEndDate == null || !date.isAfter(sellEndDate));
  }

  public Long getId() {
    return id;
  }

  public String getProductNumber() {
    return productNumber;
  }

  public String getJanCode() {
    return janCode;
  }

  public String getName() {
    return name;
  }

  public String getNameEn() {
    return nameEn;
  }

  public String getColor() {
    return color;
  }

  public BigDecimal getStandardCost() {
    return standardCost;
  }

  public BigDecimal getListPrice() {
    return listPrice;
  }

  public String getSize() {
    return size;
  }

  public UnitMeasure getSizeUnitMeasure() {
    return sizeUnitMeasure;
  }

  public UnitMeasure getWeightUnitMeasure() {
    return weightUnitMeasure;
  }

  public BigDecimal getWeight() {
    return weight;
  }

  public UnitMeasure getUnitMeasure() {
    return unitMeasure;
  }

  public TaxCategory getTaxCategory() {
    return taxCategory;
  }

  public String getProductLine() {
    return productLine;
  }

  public String getProductClass() {
    return productClass;
  }

  public String getStyle() {
    return style;
  }

  public ProductSubcategory getProductSubcategory() {
    return productSubcategory;
  }

  public ProductModel getProductModel() {
    return productModel;
  }

  public LocalDate getSellStartDate() {
    return sellStartDate;
  }

  public LocalDate getSellEndDate() {
    return sellEndDate;
  }

  public LocalDate getDiscontinuedDate() {
    return discontinuedDate;
  }
}
