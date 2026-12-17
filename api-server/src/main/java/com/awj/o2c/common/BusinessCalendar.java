package com.awj.o2c.common;

import java.time.LocalDate;
import java.time.ZoneId;

public final class BusinessCalendar {
    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

    private BusinessCalendar() {}

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static int minorUnit(String currency) {
        return switch (currency) {
            case "JPY", "KRW" -> 0;
            default -> 2;
        };
    }
}
