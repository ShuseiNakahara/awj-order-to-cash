package com.awj.o2c.sales;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalesPersonRepository extends JpaRepository<SalesPerson, Long> {
  Optional<SalesPerson> findByEmployeeNumber(String employeeNumber);

  Optional<SalesPerson> findByLoginIdAndCurrentFlagTrue(String loginId);
}
