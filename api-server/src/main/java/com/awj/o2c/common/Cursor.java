package com.awj.o2c.common;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Keyset cursor over (updated_at, business key). Stable across pages and
 * usable as an incremental-extraction watermark.
 */
public record Cursor(OffsetDateTime updatedAt, String key) {

    public String encode() {
        String raw = updatedAt.toString() + "|" + key;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            String raw = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8);
            int i = raw.indexOf('|');
            return new Cursor(OffsetDateTime.parse(raw.substring(0, i)), raw.substring(i + 1));
        } catch (RuntimeException e) {
            throw ApiException.badRequest("invalid cursor");
        }
    }

    /** Filter for updatedSince and the cursor; bind with {@link #params}. Padded: text blocks strip trailing blanks. */
    public static String where(String alias, String key) {
        String at = alias + ".updated_at";
        return " (CAST(:since AS timestamptz) IS NULL OR " + at + " >= CAST(:since AS timestamptz))\n"
            + "AND (CAST(:cAt AS timestamptz) IS NULL OR (" + at + ", " + alias + "." + key
            + ") > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))\n";
    }

    public static Map<String, Object> params(OffsetDateTime since, Cursor c) {
        Map<String, Object> m = new HashMap<>();
        m.put("since", since);
        m.put("cAt", c == null ? null : c.updatedAt());
        m.put("cKey", c == null ? null : c.key());
        return m;
    }

    public static int limit(Integer limit) {
        if (limit == null) return 100;
        if (limit < 1 || limit > 1000) throw ApiException.badRequest("limit must be between 1 and 1000");
        return limit;
    }
}
