package com.awj.o2c.sales;

import java.math.BigDecimal;

/**
 * 受注明細の価格。
 *
 * @param unitListPrice 受注日時点の価格表の価格
 * @param unitPrice 交渉後の価格。交渉していない場合は unitListPrice と同じ
 */
public record LinePrice(
    BigDecimal unitListPrice,
    BigDecimal unitPrice,
    BigDecimal unitPriceDiscount,
    SpecialOffer specialOffer) {}
