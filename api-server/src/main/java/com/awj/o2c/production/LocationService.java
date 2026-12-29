package com.awj.o2c.production;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class LocationService {
  public record LocationResponse(String name, String displayName, String stateProvince) {
    static LocationResponse of(Location l) {
      return new LocationResponse(
          ResourceType.LOCATION.nameOf(l.getLocationCode()),
          l.getName(),
          ResourceType.STATE_PROVINCE.nameOf(l.getStateProvince().getKey()));
    }
  }

  public record ShipMethodResponse(String name, String displayName) {
    static ShipMethodResponse of(ShipMethod m) {
      return new ShipMethodResponse(
          ResourceType.SHIP_METHOD.nameOf(m.getShipMethodCode()), m.getName());
    }
  }

  private final LocationRepository locations;
  private final ShipMethodRepository shipMethods;
  private final References references;

  public LocationService(
      LocationRepository locations, ShipMethodRepository shipMethods, References references) {
    this.locations = locations;
    this.shipMethods = shipMethods;
    this.references = references;
  }

  public Page<LocationResponse> locations(PageRequest page) {
    return locations.findPageByKey(
        ResourceType.LOCATION,
        Specification.unrestricted(),
        page,
        "locationCode",
        Location::getLocationCode,
        LocationResponse::of);
  }

  public LocationResponse location(String locationCode) {
    return LocationResponse.of(references.resource(Location.class, locationCode, "Location"));
  }

  public Page<ShipMethodResponse> shipMethods(PageRequest page) {
    return shipMethods.findPageByKey(
        ResourceType.SHIP_METHOD,
        Specification.unrestricted(),
        page,
        "shipMethodCode",
        ShipMethod::getShipMethodCode,
        ShipMethodResponse::of);
  }

  public ShipMethodResponse shipMethod(String shipMethodCode) {
    return ShipMethodResponse.of(
        references.resource(ShipMethod.class, shipMethodCode, "Ship method"));
  }
}
