package com.awj.o2c.sales;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SalesTaxRateRepository extends JpaRepository<SalesTaxRate, Long> {
  default TaxTable taxTable() {
    return new TaxTable(findAll());
  }
}
