package com.awj.o2c.receivables;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;

public record ApplyInput(@NotEmpty List<@Valid Application> applications) {

  /**
   * 1 件の消込。
   *
   * @param reversesApplicationId 取り消す消込。指定した場合、請求書と金額は使用しない
   */
  public record Application(
      String invoiceNumber,
      @NotBlank @Pattern(regexp = "INVOICE|CREDIT_MEMO|BANK_FEE|WRITE_OFF|ON_ACCOUNT|SUSPENSE")
          String applicationType,
      String appliedAmount,
      @NotNull LocalDate appliedDate,
      Long reversesApplicationId) {}
}
