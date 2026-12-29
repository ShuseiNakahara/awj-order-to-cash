package com.awj.o2c.person;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** 都道府県・州の表現。 */
public record StateProvinceResponse(
    String name,
    String displayName,
    String displayNameEn,
    String regionCode,
    String area,
    String salesTerritory,
    @JsonUnwrapped Audit audit) {
  public static StateProvinceResponse of(StateProvince s) {
    return new StateProvinceResponse(
        ResourceType.STATE_PROVINCE.nameOf(s.getKey()),
        s.getName(),
        s.getNameEn(),
        s.getCountryRegion().getCountryRegionCode(),
        s.getAreaName(),
        ResourceType.SALES_TERRITORY.nameOf(s.getTerritory().getTerritoryCode()),
        Audit.of(s));
  }
}
