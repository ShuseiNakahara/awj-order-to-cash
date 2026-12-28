package com.awj.o2c.receivables;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 基準日の時点で消し込まれていない残高がある請求書または赤伝。 */
public record OpenInvoice(
    String invoiceNumber,
    String invoiceType,
    String accountNumber,
    LocalDate invoiceDate,
    LocalDate dueDate,
    String currencyCode,
    BigDecimal totalDue,
    BigDecimal openAmount) {}
