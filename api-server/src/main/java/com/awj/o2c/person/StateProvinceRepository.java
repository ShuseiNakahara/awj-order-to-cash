package com.awj.o2c.person;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface StateProvinceRepository extends Repository<StateProvinceEntity, Long> {
  /** キー: 国コードと都道府県・州コード (例: JP-13)。 */
  @Query(
      """
      from StateProvinceEntity s join fetch s.territory
      where s.countryRegionCode || '-' || s.stateProvinceCode = :key
      """)
  Optional<StateProvinceEntity> findByKey(String key);

  /** 版数が一致する場合だけ更新する。同じ値でも更新し、版数を進める。 */
  @Modifying
  @Query(
      """
      update StateProvinceEntity s set s.territory.id = :territoryId
      where s.countryRegionCode || '-' || s.stateProvinceCode = :key and s.audit.rowVersion = :version
      """)
  int realign(String key, long territoryId, int version);

  @Query(
      """
      from StateProvinceEntity s join fetch s.territory
      order by s.countryRegionCode || '-' || s.stateProvinceCode
      """)
  List<StateProvinceEntity> findAll();
}
