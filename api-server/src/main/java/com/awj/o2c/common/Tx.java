package com.awj.o2c.common;

import jakarta.persistence.EntityManager;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 処理をトランザクション内で実行し、呼び出し元をデータベースのセッションに設定する (SET LOCAL app.principal)。 これにより、トリガーが created_by /
 * updated_by とステータス履歴に実際の操作者を記録する。 設定はトランザクション内に限られるため、コネクションプールでも安全に使用できる。
 *
 * <p>JPA と JdbcClient は、JpaTransactionManager が管理する同じ接続とトランザクションを使用する。 EntityManager の例外を Spring
 * の例外に変換するため、@Component ではなく @Repository を付ける。
 */
@Repository
public class Tx {
  private final TransactionTemplate template;
  private final JdbcClient jdbc;
  private final EntityManager em;

  public Tx(TransactionTemplate template, JdbcClient jdbc, EntityManager em) {
    this.template = template;
    this.jdbc = jdbc;
    this.em = em;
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

  /**
   * 変更をデータベースに反映し、管理中のエンティティをすべて切り離す。 応答とイベントに使用する値を読む前に呼び出し、トリガーが更新した監査列、JdbcClient
   * による変更、列の定義に合わせた小数の桁数を読み直せるようにする。
   */
  public void sync() {
    em.flush();
    em.clear();
  }
}
