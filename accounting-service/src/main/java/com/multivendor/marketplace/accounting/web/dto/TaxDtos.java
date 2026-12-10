package com.multivendor.marketplace.accounting.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class TaxDtos {

    private static final String TEXT = "^[^<>]*$";

    private TaxDtos() {
    }

    public record CreditNoteRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal taxableAmount,
                                    @NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String reason) {
    }

    public record SupplierRequest(@NotBlank @Size(max = 150) @Pattern(regexp = TEXT) String name,
                                  @Pattern(regexp = "^([0-9]{9})?$") String pan, boolean vatRegistered,
                                  @Size(max = 300) @Pattern(regexp = TEXT) String address) {
    }

    public record BillRequest(@NotNull UUID supplierId, @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9/_.-]+$") String billNumber,
                              @NotNull LocalDate billDate, @NotBlank @Pattern(regexp = "^[0-9]{4}$") String expenseAccount,
                              @NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String description,
                              @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal taxableAmount,
                              @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal vatAmount,
                              @Pattern(regexp = "^[A-Z_]{1,30}$") String tdsRule) {
    }

    public record PayBillRequest(@NotBlank @Pattern(regexp = "^[0-9]{4}$") String paymentAccount, @NotNull LocalDate paidOn,
                                 @NotBlank @Size(max = 60) @Pattern(regexp = "^[A-Za-z0-9/_.-]+$") String reference) {
    }

    public record DepositRequest(@NotBlank @Pattern(regexp = "^(VAT|TDS)$") String kind, @NotNull UUID periodId,
                                 @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
                                 @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9/_.-]+$") String challan,
                                 @NotNull LocalDate depositedOn, @NotBlank @Pattern(regexp = "^[0-9]{4}$") String bankAccount) {
    }

    public record PrintResponse(int printCount) {
    }
}
