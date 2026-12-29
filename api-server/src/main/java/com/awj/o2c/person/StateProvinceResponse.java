package com.awj.o2c.person;

import com.awj.o2c.common.Audit;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * 都道府県・州の表現。
 *
 * @param stateProvinceKey 国コードと都道府県・州コード (例: JP-13)
 */
public record StateProvinceResponse(
    String stateProvinceKey,
    String countryRegionCode,
    String stateProvinceCode,
    String name,
    String nameEn,
    String areaName,
    String territoryCode,
    @JsonUnwrapped Audit audit) {

  public static StateProvinceResponse of(StateProvince s) {
    return new StateProvinceResponse(
        s.getKey(),
        s.getCountryRegion().getCountryRegionCode(),
        s.getStateProvinceCode(),
        s.getName(),
        s.getNameEn(),
        s.getAreaName(),
        s.getTerritory().getTerritoryCode(),
        Audit.of(s));
  }
}
