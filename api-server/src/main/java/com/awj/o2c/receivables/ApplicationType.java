package com.awj.o2c.receivables;

import com.awj.o2c.billing.InvoiceType;

/** 消込の種別。 */
public enum ApplicationType {
  /** 入金を請求書に充当する。 */
  INVOICE,
  /** 赤伝を相殺する。 */
  CREDIT_MEMO,
  /** 得意先が差し引いた振込手数料。 */
  BANK_FEE,
  /** 少額の差額と貸倒れ。 */
  WRITE_OFF,
  /** 前受金。 */
  ON_ACCOUNT,
  /** 仮受金。 */
  SUSPENSE;

  /** 入金額を充当する。BANK_FEE と WRITE_OFF は、入金を伴わずに請求残を減らす。 */
  boolean consumesCash() {
    return this != BANK_FEE && this != WRITE_OFF;
  }

  boolean settlesInvoice() {
    return this != ON_ACCOUNT && this != SUSPENSE;
  }

  /** 消し込む伝票の種類。 */
  InvoiceType invoiceType() {
    return this == CREDIT_MEMO ? InvoiceType.CREDIT_MEMO : InvoiceType.INVOICE;
  }
}
