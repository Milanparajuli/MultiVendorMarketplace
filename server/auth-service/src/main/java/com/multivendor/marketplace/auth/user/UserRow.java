package com.multivendor.marketplace.auth.user;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A user as read by the query side (MyBatis): a flat projection, no entity state. */
public record UserRow(UUID id, String email, String phone, String fullName, UserStatus status, List<String> roles,
                      Instant lastLoginAt, Instant createdAt, Instant emailVerifiedAt) {
}
