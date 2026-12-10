package com.multivendor.marketplace.vendor.payout;

import java.util.regex.Pattern;

/** How a vendor is paid, with the format its account identifier must have. */
public enum PayoutMethod {
    /** Bank account number: 6 to 30 letters or digits. */
    BANK_TRANSFER(Pattern.compile("^[A-Za-z0-9]{6,30}$")),
    /** eSewa wallet id: a 10-digit mobile number. */
    ESEWA(Pattern.compile("^9[0-9]{9}$")),
    /** Khalti wallet id: a 10-digit mobile number. */
    KHALTI(Pattern.compile("^9[0-9]{9}$"));

    private final Pattern accountFormat;

    PayoutMethod(Pattern accountFormat) {
        this.accountFormat = accountFormat;
    }

    public boolean acceptsAccountNumber(String accountNumber) {
        return accountNumber != null && accountFormat.matcher(accountNumber).matches();
    }
}
