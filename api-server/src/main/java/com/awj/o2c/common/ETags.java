package com.awj.o2c.common;

/** ETag = quoted row_version. Weak validators (W/) are accepted on If-Match. */
public final class ETags {
    private ETags() {}

    public static String of(long rowVersion) {
        return "\"" + rowVersion + "\"";
    }

    public static int parseIfMatch(String ifMatch) {
        if (ifMatch == null) throw ApiException.preconditionFailed("If-Match is required");
        String v = ifMatch.trim();
        if (v.startsWith("W/")) v = v.substring(2);
        v = v.replace("\"", "");
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("If-Match must be the ETag returned by the API");
        }
    }

    public static void check(int expected, int actual, String what) {
        if (expected != actual) {
            throw ApiException.preconditionFailed(what + " was modified concurrently (current ETag \"" + actual + "\")");
        }
    }
}
