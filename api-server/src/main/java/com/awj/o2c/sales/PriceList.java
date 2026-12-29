package com.awj.o2c.sales;

import com.awj.o2c.common.AggregateRoot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.annotations.NaturalId;

/** 仕切価格の価格表。得意先ごとに 1 つを割り当てる。 */
@Entity
@Table(schema = "sales")
public class PriceList extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "price_list_id")
  private Long id;

  @NaturalId private String priceListCode;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "currency_code")
  private Currency currency;

  /** 価格の改定を記録する。明細は件数が多いため、コレクションとしては持たない。 */
  void revised(LocalDate startDate, List<PriceListItem> items) {
    raise(new PricesRevised(this, startDate, items));
  }

  public Long getId() {
    return id;
  }

  public String getPriceListCode() {
    return priceListCode;
  }

  public Currency getCurrency() {
    return currency;
  }
}
