package com.awj.o2c.sales;

import com.awj.o2c.common.EnumNames;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.person.Address;
import com.awj.o2c.person.BusinessEntityAddress;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 複数の用途に使用する住所は、複数の種類を持つ。addressCode は、すべての得意先を通じて一意である。 */
public record CustomerAddress(
    @NotBlank String addressCode,
    @NotEmpty List<@NotNull @Pattern(regexp = "BILLING|SHIPPING") String> addressTypes,
    @NotBlank String addressee,
    String postalCode,
    @NotBlank String stateProvince,
    @NotBlank String city,
    @NotBlank String addressLine1,
    String addressLine2) {

  /** 住所と種類の組を、住所ごとにまとめる。 */
  static List<CustomerAddress> of(Store store) {
    Map<Address, List<String>> types =
        store.getAddresses().stream()
            .collect(
                Collectors.groupingBy(
                    BusinessEntityAddress::getAddress,
                    LinkedHashMap::new,
                    Collectors.mapping(
                        a -> EnumNames.toApi(a.getAddressType().getName()), Collectors.toList())));
    return types.entrySet().stream().map(e -> of(e.getKey(), e.getValue())).toList();
  }

  private static CustomerAddress of(Address a, List<String> types) {
    return new CustomerAddress(
        a.getAddressCode(),
        types,
        a.getAddressName(),
        a.getPostalCode(),
        ResourceType.STATE_PROVINCE.nameOf(a.getStateProvince().getKey()),
        a.getCity(),
        a.getAddressLine1(),
        a.getAddressLine2());
  }
}
