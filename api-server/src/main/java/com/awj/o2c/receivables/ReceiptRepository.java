package com.awj.o2c.receivables;

import com.awj.o2c.common.PagedRepository;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ReceiptRepository extends PagedRepository<Receipt, Long> {
  Optional<Receipt> findByReceiptNumber(String receiptNumber);

  /** 入金の行をロックする。未充当の金額を同時に読まないように、消込の前にロックする。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Receipt> findWithLockByReceiptNumber(String receiptNumber);

  @Query(value = "SELECT NEXTVAL('ar.receipt_number_seq')", nativeQuery = true)
  long nextNumber();
}
