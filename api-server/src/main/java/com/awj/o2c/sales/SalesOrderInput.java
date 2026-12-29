package com.awj.o2c.sales;

import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record SalesOrderInput(
    @NotBlank String customer,
    String billingAddressCode,
    String shippingAddressCode,
    @NotBlank @Pattern(regexp = "EDI|WEB|SALES_REP|EMAIL_FAX") String orderChannel,
    String purchaseOrderNumber,
    @NotNull LocalDate orderDate,
    LocalDate dueDate,
    String comment,
    @NotEmpty @Size(max = 1000) List<@Valid Line> lines) {

  public record Line(
      @NotBlank String product,
      @NotNull Decimal quantity,
      String location,
      Money unitPrice,
      Decimal discountRate,
      LocalDate dueDate) {

    /** 価格表と特売によらず、単価または割引率を指定している。 */
    boolean isNegotiated() {
      return unitPrice != null || discountRate != null;
    }
  }
}
