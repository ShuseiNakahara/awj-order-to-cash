package com.awj.o2c.production;

import com.awj.o2c.common.Money;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** 定価と標準原価の改定。どちらか一方だけでもよい。 */
public record ProductPriceRevision(
    @NotNull LocalDate effectiveDate, Money listPrice, Money standardCost) {}
