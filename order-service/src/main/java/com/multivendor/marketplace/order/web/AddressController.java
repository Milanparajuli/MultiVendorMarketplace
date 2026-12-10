package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.order.address.AddressService;
import com.multivendor.marketplace.order.web.dto.OrderDtos.AddressRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.AddressResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The signed-in customer's delivery addresses (up to 10). */
@RestController
@RequestMapping("/api/v1/addresses")
@RequiredArgsConstructor
public class AddressController {

    private final AddressService addresses;

    /** Your saved addresses, oldest first; one is marked default. */
    @GetMapping
    public ApiResponse<List<AddressResponse>> list() {
        return ApiResponse.ok(addresses.list().stream().map(AddressResponse::from).toList(), "Addresses loaded.");
    }

    /** Save a new address. The first one becomes the default. At most 10. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<AddressResponse>> create(@Valid @RequestBody AddressRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(AddressResponse.from(addresses.create(body.toDetails(), body.makeDefault())), "Address saved."));
    }

    /** Change one of your addresses. Orders already placed keep the address they were placed with. */
    @PutMapping("/{id}")
    public ApiResponse<AddressResponse> update(@PathVariable UUID id, @Valid @RequestBody AddressRequest body) {
        return ApiResponse.ok(AddressResponse.from(addresses.update(id, body.toDetails(), body.makeDefault())), "Address updated.");
    }

    /** Remove one of your addresses. If it was the default, the oldest remaining one becomes the default. */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        addresses.delete(id);
        return ApiResponse.ok("Address removed.");
    }
}
