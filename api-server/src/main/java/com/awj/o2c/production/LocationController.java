package com.awj.o2c.production;

import jakarta.persistence.EntityManager;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商品の出荷元と運送方法。件数の少ない一覧であり、組織のデータと一緒に登録する。 */
@RestController
public class LocationController {

  public record Location(
      String locationCode, String name, String countryRegionCode, String stateProvinceCode) {}

  public record ShipMethod(String shipMethodCode, String name) {}

  private final EntityManager em;

  public LocationController(EntityManager em) {
    this.em = em;
  }

  @GetMapping("/locations")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> locations() {
    return Map.of(
        "items",
        em.createQuery(
                """
                select l.locationCode, l.name, s.countryRegionCode, s.stateProvinceCode
                from LocationEntity l join l.stateProvince s order by l.locationCode
                """,
                Location.class)
            .getResultList());
  }

  @GetMapping("/ship-methods")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> shipMethods() {
    return Map.of(
        "items",
        em.createQuery(
                "select shipMethodCode, name from ShipMethodEntity order by shipMethodCode",
                ShipMethod.class)
            .getResultList());
  }
}
