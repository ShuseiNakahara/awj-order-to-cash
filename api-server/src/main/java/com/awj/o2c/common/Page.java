package com.awj.o2c.common;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Function;

public record Page<T>(List<T> items, String nextCursor) {

    /** rows were fetched with LIMIT limit+1; the extra row only signals that more exist. */
    public static <T> Page<T> of(List<T> rows, int limit, Function<T, OffsetDateTime> updatedAt, Function<T, String> key) {
        if (rows.size() <= limit) return new Page<>(rows, null);
        List<T> page = rows.subList(0, limit);
        T last = page.get(limit - 1);
        return new Page<>(List.copyOf(page), new Cursor(updatedAt.apply(last), key.apply(last)).encode());
    }
}
