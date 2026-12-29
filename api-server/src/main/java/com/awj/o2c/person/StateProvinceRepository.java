package com.awj.o2c.person;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StateProvinceRepository extends JpaRepository<StateProvince, Long> {
  Optional<StateProvince> findByCountryRegion_CountryRegionCodeAndStateProvinceCode(
      String countryRegionCode, String stateProvinceCode);

  List<StateProvince> findAllByOrderByCountryRegion_CountryRegionCodeAscStateProvinceCodeAsc();
}
