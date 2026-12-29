package com.awj.o2c.billing;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BillingRunRepository extends JpaRepository<BillingRun, Long> {
  Optional<BillingRun> findByRunNumber(String runNumber);

  /** 締め処理を同時に 1 つだけ実行するためのロック。トランザクションの終了とともに解放される。 */
  @Query(
      value = "SELECT 1 FROM PG_ADVISORY_XACT_LOCK(HASHTEXT('billing.billing_run'))",
      nativeQuery = true)
  int lockExclusively();

  @Query(value = "SELECT NEXTVAL('billing.billing_run_number_seq')", nativeQuery = true)
  long nextNumber();
}
