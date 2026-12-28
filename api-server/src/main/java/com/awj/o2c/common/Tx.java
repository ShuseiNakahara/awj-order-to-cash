package com.awj.o2c.common;

import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 処理をトランザクション内で実行し、呼び出し元をデータベースのセッションに設定する (SET LOCAL app.principal)。 これにより、トリガーが created_by /
 * updated_by とステータス履歴に実際の操作者を記録する。 設定はトランザクション内に限られるため、コネクションプールでも安全に使用できる。
 */
@Component
public class Tx {
  private final TransactionTemplate template;
  private final JdbcClient jdbc;

  public Tx(TransactionTemplate template, JdbcClient jdbc) {
    this.template = template;
    this.jdbc = jdbc;
  }

  public <T> T run(Supplier<T> work) {
    String principal = CurrentPrincipal.get().name();
    return template.execute(status -> {
      jdbc.sql("SELECT set_config('app.principal', :p, true)")
          .param("p", principal)
          .query()
          .singleValue();
      return work.get();
    });
  }

  public <T> T read(Supplier<T> work) {
    return template.execute(status -> work.get());
  }
}
