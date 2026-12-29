package com.awj.o2c.sales;

import com.awj.o2c.common.ETags;
import com.awj.o2c.person.StateProvinceResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TerritoryController {
  public record StateProvincePatch(@NotBlank String territoryCode) {}

  private final TerritoryService service;

  public TerritoryController(TerritoryService service) {
    this.service = service;
  }

  private static ResponseEntity<StateProvinceResponse> ok(StateProvinceResponse s) {
    return ResponseEntity.ok().eTag(ETags.of(s.audit().rowVersion())).body(s);
  }

  @GetMapping("/sales-territories")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Map<String, Object> territories() {
    return Map.of("items", service.territories());
  }

  @GetMapping("/state-provinces")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Map<String, Object> stateProvinces() {
    return Map.of("items", service.stateProvinces());
  }

  @GetMapping("/state-provinces/{stateProvinceKey}")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public ResponseEntity<StateProvinceResponse> get(@PathVariable String stateProvinceKey) {
    return ok(service.stateProvince(stateProvinceKey));
  }

  @PatchMapping(
      path = "/state-provinces/{stateProvinceKey}",
      consumes = {"application/merge-patch+json", "application/json"})
  @PreAuthorize(
      "hasAuthority('SCOPE_organization.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<StateProvinceResponse> realign(
      @PathVariable String stateProvinceKey,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody StateProvincePatch patch) {
    return ok(
        service.realign(stateProvinceKey, ETags.parseIfMatch(ifMatch), patch.territoryCode()));
  }
}
