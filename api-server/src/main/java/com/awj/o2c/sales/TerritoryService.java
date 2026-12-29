package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.References;
import com.awj.o2c.person.StateProvince;
import com.awj.o2c.person.StateProvinceRepository;
import com.awj.o2c.person.StateProvinceResponse;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 販売テリトリーと、そこに属する都道府県・州。 */
@Service
@Transactional(readOnly = true)
public class TerritoryService {
  public record SalesTerritoryResponse(
      String territoryCode, String name, String countryRegionCode, String groupName) {
    static SalesTerritoryResponse of(SalesTerritory t) {
      return new SalesTerritoryResponse(
          t.getTerritoryCode(),
          t.getName(),
          t.getCountryRegion() == null ? null : t.getCountryRegion().getCountryRegionCode(),
          t.getGroupName());
    }
  }

  private final SalesTerritoryRepository territories;
  private final StateProvinceRepository stateProvinces;
  private final References references;

  public TerritoryService(
      SalesTerritoryRepository territories,
      StateProvinceRepository stateProvinces,
      References references) {
    this.territories = territories;
    this.stateProvinces = stateProvinces;
    this.references = references;
  }

  public List<SalesTerritoryResponse> territories() {
    return territories.findAll(Sort.by("territoryCode")).stream()
        .map(SalesTerritoryResponse::of)
        .toList();
  }

  public List<StateProvinceResponse> stateProvinces() {
    return stateProvinces
        .findAllByOrderByCountryRegion_CountryRegionCodeAscStateProvinceCodeAsc()
        .stream()
        .map(StateProvinceResponse::of)
        .toList();
  }

  /**
   * @param key 国コードと都道府県・州コード (例: JP-13)
   */
  private StateProvince find(String key) {
    int hyphen = key.indexOf('-');
    return stateProvinces
        .findByCountryRegion_CountryRegionCodeAndStateProvinceCode(
            key.substring(0, Math.max(hyphen, 0)), key.substring(hyphen + 1))
        .orElseThrow(() -> ApiException.notFound("State or province", key));
  }

  public StateProvinceResponse stateProvince(String key) {
    return StateProvinceResponse.of(find(key));
  }

  /** テリトリーの再編。得意先は個別に移す。過去の受注のテリトリーは変わらない。 */
  @Transactional
  public StateProvinceResponse realign(String key, int expectedVersion, String territoryCode) {
    StateProvince stateProvince = find(key);
    ETags.check(expectedVersion, stateProvince, "State or province");
    stateProvince.realign(references.byKey(SalesTerritory.class, territoryCode, "territoryCode"));
    return StateProvinceResponse.of(stateProvinces.saveAndFlush(stateProvince));
  }
}
