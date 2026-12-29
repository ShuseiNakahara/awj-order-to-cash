package com.awj.o2c.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;

public record CustomerInput(
    @NotBlank String accountNumber,
    @NotBlank String name,
    String nameKana,
    @Pattern(regexp = "[0-9]{13}") String corporateNumber,
    @NotBlank
        @Pattern(regexp = "MASS_RETAILER|SPECIALTY_DEALER|ECOMMERCE|CORPORATE|OVERSEAS_DISTRIBUTOR")
        String customerSegment,
    String parentAccountNumber,
    @NotBlank String territoryCode,
    String salesPersonNumber,
    @NotBlank String priceListCode,
    @NotBlank String paymentTermCode,
    @NotBlank @Pattern(regexp = "[A-Z]{3}") String currencyCode,
    @Pattern(regexp = "DOMESTIC|EXPORT") String taxTreatment,
    String creditLimitJpy,
    @Pattern(regexp = "EDI|EMAIL|POST|PORTAL") String invoiceDeliveryMethod,
    LocalDate onboardedOn,
    List<String> payerAliases,
    @NotEmpty List<@Valid CustomerAddress> addresses,
    List<@Valid CustomerContact> contacts) {

  public CustomerInput {
    if (payerAliases == null) payerAliases = List.of();
    if (contacts == null) contacts = List.of();
  }
}
