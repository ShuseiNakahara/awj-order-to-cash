package com.awj.o2c.receivables;

import jakarta.validation.constraints.NotBlank;

public record IdentifyInput(@NotBlank String accountNumber, Boolean registerPayerAlias) {}
