package com.awj.o2c.sales;

import com.awj.o2c.common.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record CustomerInput(
    @NotBlank String title,
    String titleKana,
    @Pattern(regexp = "[0-9]{13}") String corporateNumber,
    @NotBlank
        @Pattern(regexp = "MASS_RETAILER|SPECIALTY_DEALER|ECOMMERCE|CORPORATE|OVERSEAS_DISTRIBUTOR")
        String customerSegment,
    String parentCustomer,
    @NotBlank String salesTerritory,
    String salesEmployee,
    @NotBlank String priceList,
    @NotBlank String paymentTermCode,
    @NotBlank @Pattern(regexp = "[A-Z]{3}") String currencyCode,
    @Pattern(regexp = "DOMESTIC|EXPORT") String taxTreatment,
    Money creditLimit,
    @Pattern(regexp = "EDI|EMAIL|POST|PORTAL") String invoiceDeliveryMethod,
    LocalDate onboardDate,
    Boolean active,
    @Size(max = 100) List<@NotBlank String> payerAliases,
    @NotEmpty @Size(max = 100) List<@Valid CustomerAddress> addresses,
    @Size(max = 100) List<@Valid CustomerContact> contacts) {

  public CustomerInput {
    if (payerAliases == null) payerAliases = List.of();
    if (contacts == null) contacts = List.of();
  }
}
