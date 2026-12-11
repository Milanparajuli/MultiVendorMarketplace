package com.multivendor.marketplace.order.address;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.OrderErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** The signed-in customer's address book. Every query is scoped to the caller. */
@Service
@RequiredArgsConstructor
public class AddressService {

    static final int MAX_ADDRESSES = 10;

    private final AddressRepository addresses;

    @Transactional(readOnly = true)
    public List<Address> list() {
        return addresses.findByCustomerIdOrderByCreatedAtAsc(CurrentUser.require().id());
    }

    @Transactional(readOnly = true)
    public Address get(UUID id) {
        return own(id, CurrentUser.require().id());
    }

    /** The first address becomes the default. */
    @Transactional
    public Address create(Address.Details details, boolean makeDefault) {
        UUID customerId = CurrentUser.require().id();
        long count = addresses.countByCustomerId(customerId);
        if (count >= MAX_ADDRESSES) {
            throw new BusinessException(OrderErrorCode.ADDRESS_LIMIT_REACHED);
        }
        Address address = addresses.save(new Address(customerId, details));
        if (makeDefault || count == 0) {
            makeDefault(customerId, address);
        }
        return address;
    }

    @Transactional
    public Address update(UUID id, Address.Details details, boolean makeDefault) {
        UUID customerId = CurrentUser.require().id();
        Address address = own(id, customerId);
        address.update(details);
        if (makeDefault) {
            makeDefault(customerId, address);
        }
        return address;
    }

    /** Removing the default address makes the oldest remaining one the default. */
    @Transactional
    public void delete(UUID id) {
        UUID customerId = CurrentUser.require().id();
        Address address = own(id, customerId);
        address.clearDefault();
        addresses.flush();
        addresses.delete(address);
        addresses.flush();
        if (address.isDefaultAddress()) {
            addresses.findByCustomerIdOrderByCreatedAtAsc(customerId).stream().findFirst()
                    .ifPresent(next -> makeDefault(customerId, next));
        }
    }

    public Address own(UUID id, UUID customerId) {
        return addresses.findByIdAndCustomerId(id, customerId)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ADDRESS_NOT_FOUND));
    }

    private void makeDefault(UUID customerId, Address chosen) {
        for (Address other : addresses.findByCustomerIdOrderByCreatedAtAsc(customerId)) {
            if (other.isDefaultAddress() && !other.getId().equals(chosen.getId())) {
                other.setDefault(false);
            }
        }
        // Clear the old default first: the database allows only one at a time.
        addresses.flush();
        chosen.setDefault(true);
    }
}
