package com.awj.o2c.sales;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.person.StateProvinceResponse;
import com.awj.o2c.sales.TerritoryService.SalesTerritoryResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

@RestController
public class TerritoryController {
  private final TerritoryService service;

  public TerritoryController(TerritoryService service) {
    this.service = service;
  }

  private static ResponseEntity<StateProvinceResponse> ok(StateProvinceResponse s) {
    return ResponseEntity.ok().eTag(ETags.of(s.audit().rowVersion())).body(s);
  }

  @GetMapping("/salesTerritories")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Page<SalesTerritoryResponse> territories(PageRequest page) {
    return service.territories(page);
  }

  @GetMapping("/salesTerritories/{salesTerritory}")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public SalesTerritoryResponse territory(@PathVariable String salesTerritory) {
    return service.territory(salesTerritory);
  }

  @GetMapping("/stateProvinces")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Page<StateProvinceResponse> stateProvinces(PageRequest page) {
    return service.stateProvinces(page);
  }

  @GetMapping("/stateProvinces/{stateProvince}")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public ResponseEntity<StateProvinceResponse> stateProvince(@PathVariable String stateProvince) {
    return ok(service.stateProvince(stateProvince));
  }

  @PatchMapping(path = "/stateProvinces/{stateProvince}", consumes = "application/merge-patch+json")
  @PreAuthorize(
      "hasAuthority('SCOPE_organization.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<StateProvinceResponse> updateStateProvince(
      @PathVariable String stateProvince,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody ObjectNode patch) {
    return ok(service.updateStateProvince(stateProvince, ETags.parseIfMatch(ifMatch), patch));
  }
}
