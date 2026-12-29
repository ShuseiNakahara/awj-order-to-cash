package com.awj.o2c.finance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, String> {
  /** 会社は 1 社だけである。 */
  default Company get() {
    return findAll().getFirst();
  }
}
