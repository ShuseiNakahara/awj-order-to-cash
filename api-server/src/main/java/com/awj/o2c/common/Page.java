package com.awj.o2c.common;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Window;

public record Page<T>(List<T> items, String nextCursor) {
  /** 業務キーをカーソルとする一覧。 */
  public static <E, T> Page<T> byKey(
      Window<E> window, Function<E, T> toItem, Function<E, String> key) {
    return new Page<>(
        window.map(toItem).toList(),
        window.hasNext() ? key.apply(window.getContent().getLast()) : null);
  }
}
