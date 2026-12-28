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
  /** 参照できるテリトリー。制限がない場合、ids は空になる。 */
  public record Territories(boolean unrestricted, List<Long> ids) {
    public boolean includes(Long territoryId) {
      return unrestricted || ids.contains(territoryId);
    }
  }

  private final EntityManager em;

  public DataScope(EntityManager em) {
    this.em = em;
  }

  public Territories territories() {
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
    if (!restricted) return new Territories(true, List.of());
    return new Territories(
        false,
        em.createQuery(
                """
                select p.territory.id from SalesPersonEntity p
                where p.employee.loginId = :subject and p.employee.currentFlag and p.territory.id is not null
                """,
                Long.class)
            .setParameter("subject", p.subject())
            .getResultList());
  }

  public void assertVisible(long territoryId, String what, String key) {
    if (!territories().includes(territoryId)) {
      // 行が存在しない場合と同じ応答を返し、存在することを知らせない。
      throw ApiException.notFound(what, key);
    }
  }
}
