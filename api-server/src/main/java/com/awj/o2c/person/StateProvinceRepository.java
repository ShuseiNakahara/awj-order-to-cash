package com.awj.o2c.person;

import com.awj.o2c.common.PagedRepository;
import java.util.Optional;

public interface StateProvinceRepository extends PagedRepository<StateProvince, Long> {
  Optional<StateProvince> findByCountryRegion_CountryRegionCodeAndStateProvinceCode(
      String countryRegionCode, String stateProvinceCode);

  /** 国コードと都道府県・州コードをつないだ {@code key} (例: JP-13) で検索する。 */
  default Optional<StateProvince> findByKey(String key) {
    int hyphen = key.indexOf('-');
    return findByCountryRegion_CountryRegionCodeAndStateProvinceCode(
        key.substring(0, Math.max(hyphen, 0)), key.substring(hyphen + 1));
  }
}
