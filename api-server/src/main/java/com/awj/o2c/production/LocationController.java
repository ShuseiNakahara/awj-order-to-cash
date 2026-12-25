package com.awj.o2c.production;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where goods ship from and how: small lists, loaded with the organisation. */
@RestController
public class LocationController {

  public record Location(
      String locationCode, String name, String countryRegionCode, String stateProvinceCode) {}

  public record ShipMethod(String shipMethodCode, String name) {}

  private final JdbcClient jdbc;

  public LocationController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/locations")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> locations() {
    return Map.of(
        "items",
        jdbc.sql(
                """
                SELECT l.location_code, l.name, s.country_region_code, s.state_province_code
                FROM production.location l JOIN person.state_province s ON s.state_province_id = l.state_province_id
                ORDER BY 1
                """)
            .query((rs, i) ->
                new Location(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list());
  }

  @GetMapping("/ship-methods")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> shipMethods() {
    return Map.of(
        "items",
        jdbc.sql("SELECT ship_method_code, name FROM purchasing.ship_method ORDER BY 1")
            .query((rs, i) -> new ShipMethod(rs.getString(1), rs.getString(2)))
            .list());
  }
}
