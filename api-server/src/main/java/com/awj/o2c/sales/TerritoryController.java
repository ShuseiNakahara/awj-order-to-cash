package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.awj.o2c.person.StateProvinceEntity;
import com.awj.o2c.person.StateProvinceRepository;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 販売テリトリーと、そこに属する都道府県・州。 */
@RestController
public class TerritoryController {

  public record SalesTerritory(
      String territoryCode, String name, String countryRegionCode, String groupName) {}

  /** キー: 国コードと都道府県・州コード (例: JP-13)。 */
  public record StateProvince(
      String stateProvinceKey,
      String countryRegionCode,
      String stateProvinceCode,
      String name,
      String nameEn,
      String areaName,
      String territoryCode,
      @JsonUnwrapped Audit audit) {}

  public record StateProvincePatch(@NotBlank String territoryCode) {}

  private static final String SELECT =
      """
      SELECT s.country_region_code || '-' || s.state_province_code, s.country_region_code, s.state_province_code,
             s.name, s.name_en, s.area_name, t.territory_code,
             s.created_at, s.created_by, s.updated_at, s.updated_by, s.row_version
      FROM person.state_province s JOIN sales.sales_territory t ON t.territory_id = s.territory_id
      """;

  private final JdbcClient jdbc;
  private final StateProvinceRepository stateProvinces;
  private final Tx tx;
  private final Refs refs;
  private final Outbox outbox;

  public TerritoryController(
      JdbcClient jdbc, StateProvinceRepository stateProvinces, Tx tx, Refs refs, Outbox outbox) {
    this.jdbc = jdbc;
    this.stateProvinces = stateProvinces;
    this.tx = tx;
    this.refs = refs;
    this.outbox = outbox;
  }

  private static StateProvince row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
    return new StateProvince(
        rs.getString(1),
        rs.getString(2),
        rs.getString(3),
        rs.getString(4),
        rs.getString(5),
        rs.getString(6),
        rs.getString(7),
        Audit.from(rs));
  }

  private static StateProvince stateProvince(StateProvinceEntity s) {
    return new StateProvince(
        s.countryRegionCode() + "-" + s.stateProvinceCode(),
        s.countryRegionCode(),
        s.stateProvinceCode(),
        s.name(),
        s.nameEn(),
        s.areaName(),
        s.territory().territoryCode(),
        s.audit());
  }

  private StateProvince load(String key) {
    tx.sync();
    return stateProvinces
        .findByKey(key)
        .map(TerritoryController::stateProvince)
        .orElseThrow(() -> ApiException.notFound("State or province", key));
  }

  @GetMapping("/sales-territories")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Map<String, Object> territories() {
    return Map.of(
        "items",
        jdbc.sql(
                """
                SELECT territory_code, name, country_region_code, group_name FROM sales.sales_territory ORDER BY 1
                """)
            .query((rs, i) ->
                new SalesTerritory(
                    rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list());
  }

  @GetMapping("/state-provinces")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Map<String, Object> stateProvinces() {
    return Map.of("items", jdbc.sql(SELECT + " ORDER BY 1").query(TerritoryController::row).list());
  }

  @GetMapping("/state-provinces/{stateProvinceKey}")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public ResponseEntity<StateProvince> get(@PathVariable String stateProvinceKey) {
    StateProvince s = tx.read(() -> load(stateProvinceKey));
    return ResponseEntity.ok().eTag(ETags.of(s.audit().rowVersion())).body(s);
  }

  /** テリトリーの再編。得意先は個別に移す。過去の受注のテリトリーは変わらない。 */
  @PatchMapping(
      path = "/state-provinces/{stateProvinceKey}",
      consumes = {"application/merge-patch+json", "application/json"})
  @PreAuthorize(
      "hasAuthority('SCOPE_organization.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<StateProvince> realign(
      @PathVariable String stateProvinceKey,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody StateProvincePatch patch) {
    int expected = ETags.parseIfMatch(ifMatch);
    StateProvince s =
        tx.run(() -> {
          StateProvince before = load(stateProvinceKey);
          ETags.check(expected, before.audit().rowVersion(), "State or province");
          long territoryId = refs.territory(patch.territoryCode()).getId();
          int updated = stateProvinces.realign(stateProvinceKey, territoryId, expected);
          if (updated == 0)
            throw ApiException.preconditionFailed("State or province was modified concurrently");
          StateProvince after = load(stateProvinceKey);
          outbox.publish(
              "StateProvince",
              stateProvinceKey,
              "StateProvinceRealigned",
              BusinessCalendar.today(),
              after);
          return after;
        });
    return ResponseEntity.ok().eTag(ETags.of(s.audit().rowVersion())).body(s);
  }
}
