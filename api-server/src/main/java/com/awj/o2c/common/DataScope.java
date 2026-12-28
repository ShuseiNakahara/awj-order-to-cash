package com.awj.o2c.common;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 行単位のデータ参照範囲。 営業系のロールが {@code sales.rep} だけの利用者は、担当テリトリーの得意先とその伝票だけを参照できる。 担当テリトリーは、login_id
 * がトークンの subject と一致する営業担当者の、現在のテリトリーである。 有効なスコープを持つその他の利用者は、すべての行を参照できる。 対応する従業員がいない sales.rep
 * は、どの行も参照できない。
 */
@Component
public class DataScope {
  private final EntityManager em;

  public DataScope(EntityManager em) {
    this.em = em;
  }

  /** 制限がない場合は null、それ以外は参照できるテリトリーの ID を返す (空の場合もある)。 */
  public List<Long> territories() {
    CurrentPrincipal p = CurrentPrincipal.get();
    boolean restricted =
        p.hasRole(Roles.SALES_REP)
            && !p.hasAnyRole(
                Roles.SALES_MANAGER,
                Roles.ADMIN,
                Roles.AUDITOR,
                Roles.CREDIT,
                Roles.BILLING,
                Roles.AR,
                Roles.FINANCE,
                Roles.WAREHOUSE);
    if (!restricted) return null;
    return em.createQuery(
            """
            select p.territory.id from SalesPersonEntity p
            where p.employee.loginId = :subject and p.employee.currentFlag and p.territory.id is not null
            """,
            Long.class)
        .setParameter("subject", p.subject())
        .getResultList();
  }

  /** テリトリー ID の列に対する SQL の条件。:scopeTerritories をバインドする。 */
  public static String predicate(String column, List<Long> scope) {
    // Java のテキストブロックは前後の SQL の行末の空白を取り除くため、空白を補う
    if (scope == null) return " TRUE\n";
    if (scope.isEmpty()) return " FALSE\n";
    return " " + column + " = ANY(:scopeTerritories)\n";
  }

  public static Long[] array(List<Long> scope) {
    return scope == null ? new Long[0] : scope.toArray(Long[]::new);
  }

  public void assertVisible(long territoryId, String what, String key) {
    List<Long> scope = territories();
    if (scope != null && !scope.contains(territoryId)) {
      // 行が存在しない場合と同じ応答を返し、存在することを知らせない。
      throw ApiException.notFound(what, key);
    }
  }
}
