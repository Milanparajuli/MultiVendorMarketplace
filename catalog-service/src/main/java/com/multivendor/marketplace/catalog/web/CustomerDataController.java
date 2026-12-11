package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.customer.CustomerData;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class CustomerDataController {

    private final CustomerData data;

    /** Reviews, questions, wishlist, stock alerts and recently viewed: the catalogue part of "download my data". Signed-in customer. */
    @GetMapping("/api/v1/catalog/my-data")
    public ApiResponse<Map<String, Object>> export() {
        return ApiResponse.ok(data.export(CurrentUser.require().id()), "Your catalogue data.");
    }
}
