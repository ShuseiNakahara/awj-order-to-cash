package com.awj.o2c.common;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * API の enum の値 (例: ORDER_ADMINISTRATOR) と、AdventureWorks に従うデータベースの名称 (例: Order Administrator)
 * を変換する。
 */
public final class EnumNames {
  private EnumNames() {}

  public static String toApi(String databaseName) {
    return databaseName.toUpperCase(Locale.ROOT).replace(' ', '_');
  }

  public static String toDatabase(String apiValue) {
    return Arrays.stream(apiValue.split("_"))
        .map(word -> word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT))
        .collect(Collectors.joining(" "));
  }
}
