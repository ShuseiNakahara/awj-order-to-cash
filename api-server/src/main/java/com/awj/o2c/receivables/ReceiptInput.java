package com.awj.o2c.receivables;

import com.awj.o2c.common.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record ReceiptInput(
    @NotNull LocalDate receiptDate,
    @NotBlank @Pattern(regexp = "BANK_TRANSFER|ELECTRONIC_RECORD|CHECK|OFFSET")
        String paymentMethod,
    @NotBlank String bankAccountCode,
    String bankStatementReference,
    @NotBlank String payer,
    @NotNull @Valid Money amount) {}
