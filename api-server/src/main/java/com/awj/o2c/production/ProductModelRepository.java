package com.awj.o2c.production;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductModelRepository extends JpaRepository<ProductModel, Long> {
  Optional<ProductModel> findByProductModelCode(String productModelCode);
}
