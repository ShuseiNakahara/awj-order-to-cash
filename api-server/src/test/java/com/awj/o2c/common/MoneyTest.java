package com.awj.o2c.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  void amount_roundTrips_withTheSameSignInUnitsAndNanos() {
    assertThat(Money.of(new BigDecimal("-0.5"), "USD"))
        .isEqualTo(new Money("USD", "0", -500000000));
    for (String amount : new String[] {"-12.34", "0", "0.0001", "598806"}) {
      BigDecimal value = new BigDecimal(amount);
      assertThat(Money.of(value, "USD").toDecimal("amount")).isEqualByComparingTo(value);
    }
  }

  @Test
  void invalidAmounts_areRejected() {
    for (Money invalid :
        new Money[] {
          new Money("USD", "1.5", 0),
          new Money("USD", "1", -500000000),
          new Money("USD", "0", 1000000000),
          new Money("USD", "0", 10000)
        }) {
      assertThatThrownBy(() -> invalid.toDecimal("amount"))
          .as(invalid.toString())
          .isInstanceOf(ApiException.class);
    }
  }
}
