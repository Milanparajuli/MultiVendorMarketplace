package com.multivendor.marketplace.finance.web;

import com.multivendor.marketplace.finance.payout.PayoutSchedule;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The days the marketplace pays its stores. Read by ADMIN or FINANCE; set by ADMIN. */
@RestController
@RequestMapping("/api/v1/admin/finance/payout-schedule")
public class AdminPayoutScheduleController {

    private final PayoutSchedule schedule;

    public AdminPayoutScheduleController(PayoutSchedule schedule) {
        this.schedule = schedule;
    }

    /** data is null until the admin sets the payout days (until then no store is ever due). */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
    public ApiResponse<PayoutSchedule.Schedule> get() {
        return ApiResponse.ok(schedule.current().orElse(null), "Payout days loaded.");
    }

    /**
     * WEEKLY with weekdays (1 Monday .. 7 Sunday), or MONTHLY with dates (1..31; past the month's end means its
     * last day). On those days the stores owed money show as due, and as overdue until they are paid.
     */
    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PayoutSchedule.Schedule> set(@Valid @RequestBody ScheduleRequest body) {
        return ApiResponse.ok(schedule.set(body.frequency(), body.weekdays(), body.monthDays()), "Payout days saved.");
    }

    public record ScheduleRequest(@NotNull PayoutSchedule.Frequency frequency, @Size(max = 7) List<Integer> weekdays,
                                  @Size(max = 31) List<Integer> monthDays) {
    }
}
