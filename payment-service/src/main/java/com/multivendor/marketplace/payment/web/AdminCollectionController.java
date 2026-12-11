package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.collection.Collections;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
public class AdminCollectionController {

    private final Collections collections;

    public AdminCollectionController(Collections collections) {
        this.collections = collections;
    }

    /**
     * Money received per day: cash on delivery against online (eSewa, Khalti, QR, bank transfer), with today's
     * totals first. Dates are in the marketplace's time zone; default the last 30 days; at most 92. FINANCE or ADMIN.
     */
    @GetMapping("/api/v1/admin/payments/collections")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<Collections.Report> collections(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate end = to == null ? collections.today() : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        return ApiResponse.ok(collections.between(start, end), "Collections loaded.");
    }
}
