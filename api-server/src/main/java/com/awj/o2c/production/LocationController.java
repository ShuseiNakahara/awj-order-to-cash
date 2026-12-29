package com.awj.o2c.production;

import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商品の出荷元と運送方法。件数の少ない一覧であり、組織のデータと一緒に登録する。 */
@RestController
public class LocationController {
  private final LocationService service;

  public LocationController(LocationService service) {
    this.service = service;
  }

  @GetMapping("/locations")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> locations() {
    return Map.of("items", service.locations());
  }

  @GetMapping("/ship-methods")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> shipMethods() {
    return Map.of("items", service.shipMethods());
  }
}
