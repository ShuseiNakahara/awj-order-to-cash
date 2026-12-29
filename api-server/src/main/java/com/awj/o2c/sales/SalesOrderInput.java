package com.awj.o2c.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;

public record SalesOrderInput(
    @NotBlank String accountNumber,
    String billToAddressCode,
    String shipToAddressCode,
    @NotBlank @Pattern(regexp = "EDI|WEB|SALES_REP|EMAIL_FAX") String orderChannel,
    String purchaseOrderNumber,
    @NotNull LocalDate orderDate,
    LocalDate dueDate,
    String comment,
    @NotEmpty List<@Valid Line> lines) {

  public record Line(
      @NotBlank String productNumber,
      @NotBlank String quantity,
      String locationCode,
      String unitPrice,
      String unitPriceDiscount,
      LocalDate dueDate) {

    /** 価格表と特売によらず、単価または値引率を指定している。 */
    boolean isNegotiated() {
      return unitPrice != null || unitPriceDiscount != null;
    }
  }
}
