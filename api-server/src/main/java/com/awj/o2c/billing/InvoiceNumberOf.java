package com.awj.o2c.billing;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 出荷または返品の ID と、その請求書または赤伝の番号。 */
public record InvoiceNumberOf(Long id, String invoiceNumber) {
  /** 請求済みの ID だけを含むマップ。 */
  public static Map<Long, String> byId(List<InvoiceNumberOf> numbers) {
    return numbers.stream()
        .collect(Collectors.toMap(InvoiceNumberOf::id, InvoiceNumberOf::invoiceNumber));
  }
}
