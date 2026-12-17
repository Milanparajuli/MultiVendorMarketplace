package com.multivendor.marketplace.communication.code;

/** What a one-time code proves. Each purpose has its own codes: a reset code cannot verify an email. */
public enum CodePurpose {
    EMAIL_VERIFICATION,
    PASSWORD_RESET,
    SIGN_IN
}
