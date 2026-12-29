package com.awj.o2c.production;

import com.awj.o2c.common.PagedRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends PagedRepository<Product, Long> {
  Optional<Product> findByProductNumber(String productNumber);

  List<Product> findByProductNumberIn(Collection<String> productNumbers);
}
