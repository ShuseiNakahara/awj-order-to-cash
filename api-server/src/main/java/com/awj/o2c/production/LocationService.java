package com.awj.o2c.production;

import com.awj.o2c.person.StateProvince;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class LocationService {
  public record LocationResponse(
      String locationCode, String name, String countryRegionCode, String stateProvinceCode) {
    static LocationResponse of(Location l) {
      StateProvince s = l.getStateProvince();
      return new LocationResponse(
          l.getLocationCode(),
          l.getName(),
          s.getCountryRegion().getCountryRegionCode(),
          s.getStateProvinceCode());
    }
  }

  public record ShipMethodResponse(String shipMethodCode, String name) {
    static ShipMethodResponse of(ShipMethod m) {
      return new ShipMethodResponse(m.getShipMethodCode(), m.getName());
    }
  }

  private final LocationRepository locations;
  private final ShipMethodRepository shipMethods;

  public LocationService(LocationRepository locations, ShipMethodRepository shipMethods) {
    this.locations = locations;
    this.shipMethods = shipMethods;
  }

  public List<LocationResponse> locations() {
    return locations.findAll(Sort.by("locationCode")).stream().map(LocationResponse::of).toList();
  }

  public List<ShipMethodResponse> shipMethods() {
    return shipMethods.findAll(Sort.by("shipMethodCode")).stream()
        .map(ShipMethodResponse::of)
        .toList();
  }
}
