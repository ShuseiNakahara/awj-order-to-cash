package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.MergePatch;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.person.StateProvince;
import com.awj.o2c.person.StateProvinceRepository;
import com.awj.o2c.person.StateProvinceResponse;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

/** 販売テリトリーと、そこに属する都道府県・州。 */
@Service
@Transactional(readOnly = true)
public class TerritoryService {
  public record SalesTerritoryResponse(
      String name, String displayName, String regionCode, String group) {
    static SalesTerritoryResponse of(SalesTerritory t) {
      return new SalesTerritoryResponse(
          ResourceType.SALES_TERRITORY.nameOf(t.getTerritoryCode()),
          t.getName(),
          t.getCountryRegion() == null ? null : t.getCountryRegion().getCountryRegionCode(),
          t.getGroupName());
    }
  }

  /** 都道府県・州の、更新できる項目。 */
  record StateProvincePatch(@NotBlank String salesTerritory) {}

  private final SalesTerritoryRepository territories;
  private final StateProvinceRepository stateProvinces;
  private final References references;
  private final MergePatch mergePatch;

  public TerritoryService(
      SalesTerritoryRepository territories,
      StateProvinceRepository stateProvinces,
      References references,
      MergePatch mergePatch) {
    this.territories = territories;
    this.stateProvinces = stateProvinces;
    this.references = references;
    this.mergePatch = mergePatch;
  }

  public Page<SalesTerritoryResponse> territories(PageRequest page) {
    return territories.findPageByKey(
        ResourceType.SALES_TERRITORY,
        Specification.unrestricted(),
        page,
        "territoryCode",
        SalesTerritory::getTerritoryCode,
        SalesTerritoryResponse::of);
  }

  public SalesTerritoryResponse territory(String territoryCode) {
    return SalesTerritoryResponse.of(
        references.resource(SalesTerritory.class, territoryCode, "Sales territory"));
  }

  public Page<StateProvinceResponse> stateProvinces(PageRequest page) {
    return stateProvinces.findPageByKey(
        ResourceType.STATE_PROVINCE,
        Specification.unrestricted(),
        page,
        "id",
        StateProvince::getId,
        Long::valueOf,
        StateProvinceResponse::of);
  }

  private StateProvince find(String key) {
    return stateProvinces
        .findByKey(key)
        .orElseThrow(() -> ApiException.notFound("State or province", key));
  }

  public StateProvinceResponse stateProvince(String key) {
    return StateProvinceResponse.of(find(key));
  }

  /** テリトリーの再編。得意先は個別に移す。過去の受注のテリトリーは変わらない。 */
  @Transactional
  public StateProvinceResponse updateStateProvince(
      String key, int expectedVersion, ObjectNode patch) {
    StateProvince stateProvince = find(key);
    ETags.check(expectedVersion, stateProvince, "State or province");
    StateProvincePatch updated =
        mergePatch.apply(StateProvinceResponse.of(stateProvince), patch, StateProvincePatch.class);
    stateProvince.realign(
        references.byName(
            SalesTerritory.class,
            ResourceType.SALES_TERRITORY,
            updated.salesTerritory(),
            "salesTerritory"));
    return StateProvinceResponse.of(stateProvinces.saveAndFlush(stateProvince));
  }
}
