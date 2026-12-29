package com.awj.o2c.production;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.production.LocationService.LocationResponse;
import com.awj.o2c.production.LocationService.ShipMethodResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 商品の出荷元と運送方法。組織のデータと一緒に登録する。 */
@RestController
public class LocationController {
  private final LocationService service;

  public LocationController(LocationService service) {
    this.service = service;
  }

  @GetMapping("/locations")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<LocationResponse> locations(PageRequest page) {
    return service.locations(page);
  }

  @GetMapping("/locations/{location}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public LocationResponse location(@PathVariable String location) {
    return service.location(location);
  }

  @GetMapping("/shipMethods")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<ShipMethodResponse> shipMethods(PageRequest page) {
    return service.shipMethods(page);
  }

  @GetMapping("/shipMethods/{shipMethod}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public ShipMethodResponse shipMethod(@PathVariable String shipMethod) {
    return service.shipMethod(shipMethod);
  }
}
