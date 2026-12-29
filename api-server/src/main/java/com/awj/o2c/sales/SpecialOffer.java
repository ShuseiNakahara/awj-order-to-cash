package com.awj.o2c.sales;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.production.Product;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.hibernate.annotations.NaturalId;

/** 数量値引きとキャンペーン。 */
@Entity
@Table(schema = "sales")
public class SpecialOffer extends AggregateRoot {
  /** 特売なし。すべての商品が属する。 */
  public static final String NO_DISCOUNT = "NO_DISCOUNT";

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "special_offer")
  @SequenceGenerator(
      name = "special_offer",
      schema = "sales",
      sequenceName = "special_offer_special_offer_id_seq",
      allocationSize = 50)
  @Column(name = "special_offer_id")
  private Long id;

  @NaturalId private String specialOfferCode;
  private String description;
  private BigDecimal discountPct;
  private String type;
  private String category;
  private LocalDate startDate;
  private LocalDate endDate;
  private int minQty;
  private Integer maxQty;

  @OneToMany(mappedBy = "specialOffer", cascade = CascadeType.PERSIST)
  private List<SpecialOfferProduct> products = new ArrayList<>();

  protected SpecialOffer() {}

  public SpecialOffer(String specialOfferCode, SpecialOfferInput in, Collection<Product> products) {
    this.specialOfferCode = specialOfferCode;
    description = in.description();
    discountPct = Decimals.price(Decimals.required("discountRate", in.discountRate()));
    type = in.offerType();
    category = in.category();
    startDate = in.firstDate();
    endDate = in.lastDate();
    minQty = in.minQuantity() == null ? 0 : in.minQuantity();
    maxQty = in.maxQuantity();
    for (Product p : Set.copyOf(products)) this.products.add(new SpecialOfferProduct(this, p));
    raise(new SpecialOfferEvent.SpecialOfferCreated(this));
  }

  /** 対象の商品を追加する。 */
  public void addProduct(Product product) {
    if (getProducts().contains(product)) {
      throw ApiException.conflict(
          "duplicate",
          "Product '"
              + product.getProductNumber()
              + "' is already in special offer '"
              + specialOfferCode
              + "'");
    }
    products.add(new SpecialOfferProduct(this, product));
    raise(new SpecialOfferEvent.SpecialOfferProductAdded(this, product));
  }

  public Long getId() {
    return id;
  }

  public String getSpecialOfferCode() {
    return specialOfferCode;
  }

  public String getDescription() {
    return description;
  }

  public BigDecimal getDiscountPct() {
    return discountPct;
  }

  public String getType() {
    return type;
  }

  public String getCategory() {
    return category;
  }

  public LocalDate getStartDate() {
    return startDate;
  }

  public LocalDate getEndDate() {
    return endDate;
  }

  public int getMinQty() {
    return minQty;
  }

  public Integer getMaxQty() {
    return maxQty;
  }

  public List<Product> getProducts() {
    return products.stream().map(SpecialOfferProduct::getProduct).toList();
  }
}
