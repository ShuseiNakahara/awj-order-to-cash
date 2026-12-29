package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** 住所と連絡先を持つもの、つまり店舗または人。下位のクラスは、主キーを共有する別のテーブルに対応する。 */
@Entity
@Inheritance(strategy = InheritanceType.JOINED)
@Table(schema = "person")
public abstract class BusinessEntity extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "business_entity")
  @SequenceGenerator(
      name = "business_entity",
      schema = "person",
      sequenceName = "business_entity_business_entity_id_seq",
      allocationSize = 50)
  @Column(name = "business_entity_id")
  private Long id;

  @OneToMany(mappedBy = "businessEntity", cascade = CascadeType.PERSIST)
  private List<BusinessEntityAddress> addresses = new ArrayList<>();

  @OneToMany(mappedBy = "businessEntity", cascade = CascadeType.PERSIST)
  private List<BusinessEntityContact> contacts = new ArrayList<>();

  public void addAddress(Address address, AddressType type) {
    addresses.add(new BusinessEntityAddress(this, address, type));
  }

  public void addContact(Person person, ContactType type) {
    contacts.add(new BusinessEntityContact(this, person, type));
  }

  public Long getId() {
    return id;
  }

  /** 住所コードと種類の順に並べた住所。 */
  public List<BusinessEntityAddress> getAddresses() {
    return addresses.stream()
        .sorted(
            Comparator.comparing((BusinessEntityAddress a) -> a.getAddress().getAddressCode())
                .thenComparing(a -> a.getAddressType().getName()))
        .toList();
  }

  /** 登録した順に並べた連絡先。 */
  public List<BusinessEntityContact> getContacts() {
    return contacts.stream()
        .sorted(
            Comparator.comparing((BusinessEntityContact c) -> c.getPerson().getId())
                .thenComparing(c -> c.getContactType().getName()))
        .toList();
  }

  /**
   * 指定した種類の住所。
   *
   * @param addressCode 住所コード。null の場合は、最初の住所を返す
   */
  public Optional<Address> findAddress(String type, String addressCode) {
    return getAddresses().stream()
        .filter(a -> a.getAddressType().getName().equals(type))
        .map(BusinessEntityAddress::getAddress)
        .filter(a -> addressCode == null || a.getAddressCode().equals(addressCode))
        .findFirst();
  }
}
