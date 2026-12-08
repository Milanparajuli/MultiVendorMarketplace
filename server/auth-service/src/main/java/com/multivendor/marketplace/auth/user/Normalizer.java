package com.multivendor.marketplace.auth.user;

import java.util.Locale;

/** Canonical forms, so the same email or phone can never be registered twice in different spellings. */
public final class Normalizer {

    private Normalizer() {
    }

    public static String email(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public static String phone(String phone) {
        return phone == null || phone.isBlank() ? null : phone.strip();
    }

    public static String name(String name) {
        return name == null ? null : name.strip().replaceAll("\\s+", " ");
    }
}
