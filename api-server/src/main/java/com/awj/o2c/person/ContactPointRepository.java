package com.awj.o2c.person;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** 関係者 (店舗と人) の住所と連絡先。 */
public interface ContactPointRepository extends Repository<BusinessEntityEntity, Long> {
  @Query(
      """
      from BusinessEntityAddressEntity b join fetch b.address a join fetch a.stateProvince join fetch b.addressType t
      where b.businessEntity.id in :businessEntityIds order by b.businessEntity.id, a.addressCode, t.name
      """)
  List<BusinessEntityAddressEntity> findAddresses(Collection<Long> businessEntityIds);

  @Query(
      """
      from BusinessEntityContactEntity b join fetch b.person p join fetch b.contactType t
      where b.businessEntity.id in :businessEntityIds order by b.businessEntity.id, p.id, t.name
      """)
  List<BusinessEntityContactEntity> findContacts(Collection<Long> businessEntityIds);

  @Query(
      """
      select a from BusinessEntityAddressEntity b join b.address a
      where b.businessEntity.id = :businessEntityId and b.addressType.name = :type
        and (:addressCode is null or a.addressCode = :addressCode)
      order by a.addressCode
      """)
  List<AddressEntity> findAddressesOfType(
      long businessEntityId, String type, String addressCode, Limit limit);

  @Query("from AddressTypeEntity t where t.name in :names")
  List<AddressTypeEntity> findAddressTypes(Collection<String> names);

  @Query("from PhoneNumberTypeEntity t where t.name = :name")
  PhoneNumberTypeEntity findPhoneNumberType(String name);
}
