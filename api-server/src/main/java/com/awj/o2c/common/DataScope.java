package com.awj.o2c.common;

import com.awj.o2c.sales.SalesPerson;
import com.awj.o2c.sales.SalesPersonRepository;
import com.awj.o2c.sales.SalesTerritory;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

/**
 * 行単位のデータ参照範囲。営業系のロールが {@code sales.rep} だけの利用者は、担当テリトリーの得意先とその伝票だけを参照できる。 担当テリトリーは、login_id がトークンの
 * subject と一致する営業担当者の、現在のテリトリーである。 有効なスコープを持つその他の利用者は、すべての行を参照できる。対応する従業員がいない sales.rep
 * は、どの行も参照できない。
 */
@Component
public class DataScope {
  private final SalesPersonRepository salesPeople;

  public DataScope(SalesPersonRepository salesPeople) {
    this.salesPeople = salesPeople;
  }

  private static boolean isRestricted(CurrentPrincipal p) {
    return p.hasRole(Roles.SALES_REP)
        && !p.hasAnyRole(
            Roles.SALES_MANAGER,
            Roles.ADMIN,
            Roles.AUDITOR,
            Roles.CREDIT,
            Roles.BILLING,
            Roles.AR,
            Roles.FINANCE,
            Roles.WAREHOUSE);
  }

  private Optional<Long> assignedTerritory(CurrentPrincipal p) {
    return salesPeople
        .findByLoginIdAndCurrentFlagTrue(p.subject())
        .map(SalesPerson::getTerritory)
        .map(SalesTerritory::getId);
  }

  /**
   * 参照できる行だけに絞り込む条件。
   *
   * @param territory 行からテリトリーへの経路 (例: "customer.territory")
   */
  public <T> Specification<T> visible(String territory) {
    CurrentPrincipal p = CurrentPrincipal.get();
    if (!isRestricted(p)) return Specification.unrestricted();
    return assignedTerritory(p)
        .map(id -> Specs.<T>equal(territory + ".id", id))
        .orElse((root, query, cb) -> cb.disjunction());
  }

  /**
   * 参照できない行の場合に 404 とする。
   *
   * @param territory 行のテリトリー。得意先が決まっていない入金では null
   */
  public void assertVisible(SalesTerritory territory, String what, String key) {
    CurrentPrincipal p = CurrentPrincipal.get();
    if (!isRestricted(p)) return;
    if (territory == null
        || assignedTerritory(p).filter(id -> id.equals(territory.getId())).isEmpty()) {
      // 行が存在しない場合と同じ応答を返し、存在することを知らせない。
      throw ApiException.notFound(what, key);
    }
  }
}
