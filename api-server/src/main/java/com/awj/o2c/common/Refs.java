package com.awj.o2c.common;

import com.awj.o2c.finance.PaymentTermEntity;
import com.awj.o2c.person.ContactTypeEntity;
import com.awj.o2c.person.StateProvinceEntity;
import com.awj.o2c.production.LocationEntity;
import com.awj.o2c.production.ProductEntity;
import com.awj.o2c.production.ProductSubcategoryEntity;
import com.awj.o2c.production.ShipMethodEntity;
import com.awj.o2c.sales.CurrencyEntity;
import com.awj.o2c.sales.CurrencyRateEntity;
import com.awj.o2c.sales.CustomerEntity;
import com.awj.o2c.sales.PriceListEntity;
import com.awj.o2c.sales.SalesPersonEntity;
import com.awj.o2c.sales.SalesTerritoryEntity;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 要求に含まれる業務キーから、参照先のエンティティを取得する (存在しない場合は 422)。伝票番号の採番も行う。 */
@Component
public class Refs {
  public record CurrencyRate(CurrencyRateEntity entity, BigDecimal toJpy) {}

  private final EntityManager em;
  private final JdbcClient jdbc;

  public Refs(EntityManager em, JdbcClient jdbc) {
    this.em = em;
    this.jdbc = jdbc;
  }

  private <T> T find(Class<T> type, String hql, String key, String what) {
    T found = em.createQuery(hql, type).setParameter("k", key).getSingleResultOrNull();
    if (found == null)
      throw ApiException.unprocessable("unknown-reference", "Unknown " + what + " '" + key + "'");
    return found;
  }

  /** 次の伝票番号 (例: SO-202504-000001)。 */
  public String nextNumber(String prefix, LocalDate date, String sequence) {
    long n =
        jdbc.sql("SELECT nextval(CAST(:s AS regclass))")
            .param("s", sequence)
            .query(Long.class)
            .single();
    return "%s-%tY%<tm-%06d".formatted(prefix, date, n);
  }

  public SalesTerritoryEntity territory(String code) {
    return find(
        SalesTerritoryEntity.class,
        "from SalesTerritoryEntity where territoryCode = :k",
        code,
        "territoryCode");
  }

  public SalesPersonEntity salesPersonOrNull(String code) {
    return code == null
        ? null
        : find(
            SalesPersonEntity.class,
            "from SalesPersonEntity where employee.employeeNumber = :k",
            code,
            "salesPersonNumber");
  }

  public PriceListEntity priceList(String code) {
    return find(
        PriceListEntity.class,
        "from PriceListEntity where priceListCode = :k",
        code,
        "priceListCode");
  }

  public LocationEntity location(String code) {
    return find(
        LocationEntity.class, "from LocationEntity where locationCode = :k", code, "locationCode");
  }

  public ShipMethodEntity shipMethod(String code) {
    return find(
        ShipMethodEntity.class,
        "from ShipMethodEntity where shipMethodCode = :k",
        code,
        "shipMethodCode");
  }

  public ContactTypeEntity contactType(String name) {
    return find(
        ContactTypeEntity.class, "from ContactTypeEntity where name = :k", name, "contactType");
  }

  public ProductSubcategoryEntity subcategory(String code) {
    return find(
        ProductSubcategoryEntity.class,
        "from ProductSubcategoryEntity where subcategoryCode = :k",
        code,
        "subcategoryCode");
  }

  public ProductEntity product(String productNumber) {
    return find(
        ProductEntity.class,
        "from ProductEntity where productNumber = :k",
        productNumber,
        "productNumber");
  }

  public CustomerEntity customer(String code) {
    return find(
        CustomerEntity.class,
        "from CustomerEntity c join fetch c.store join fetch c.priceList where c.accountNumber = :k",
        code,
        "accountNumber");
  }

  public StateProvinceEntity stateProvince(String countryRegionCode, String stateProvinceCode) {
    return find(
        StateProvinceEntity.class,
        "from StateProvinceEntity where countryRegionCode || '-' || stateProvinceCode = :k",
        countryRegionCode + "-" + stateProvinceCode,
        "state or province");
  }

  /** 指定日以前で最新の、対 JPY レート。JPY 自体の場合、entity は null になる。 */
  public CurrencyRate currencyRate(String currency, LocalDate date) {
    if (currency.equals("JPY")) return new CurrencyRate(null, BigDecimal.ONE);
    return em
        .createQuery(
            """
            from CurrencyRateEntity where fromCurrencyCode = :currency and toCurrencyCode = 'JPY'
              and currencyRateDate <= :date order by currencyRateDate desc
            """,
            CurrencyRateEntity.class)
        .setParameter("currency", currency)
        .setParameter("date", date)
        .setMaxResults(1)
        .getResultList()
        .stream()
        .map(r -> new CurrencyRate(r, r.averageRate()))
        .findFirst()
        .orElseThrow(
            () -> ApiException.unprocessable("currency-rate", "No currency rate for " + currency));
  }

  public PaymentTermEntity paymentTerm(String code) {
    return find(
        PaymentTermEntity.class,
        "from PaymentTermEntity where paymentTermCode = :k",
        code,
        "paymentTermCode");
  }

  public void currency(String code) {
    find(CurrencyEntity.class, "from CurrencyEntity where currencyCode = :k", code, "currencyCode");
  }
}
