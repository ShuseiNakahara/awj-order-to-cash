package com.awj.o2c.receivables;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record ReceiptInput(
    @NotNull LocalDate receiptDate,
    @NotBlank @Pattern(regexp = "BANK_TRANSFER|ELECTRONIC_RECORD|CHECK|OFFSET")
        String paymentMethod,
    @NotBlank String bankAccountCode,
    String bankStatementRef,
    @NotBlank String payerName,
    @NotBlank String currencyCode,
    @NotBlank String amount) {}
