package com.multivendor.marketplace.vendor;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum VendorErrorCode implements ErrorCode {

    VENDOR_NOT_FOUND(HttpStatus.NOT_FOUND, "Vendor not found."),
    APPLICATION_ALREADY_EXISTS(HttpStatus.CONFLICT, "You already have an open vendor application or an active store."),
    AGREEMENT_VERSION_OUTDATED(HttpStatus.UNPROCESSABLE_CONTENT, "Please review and accept the current vendor agreement."),
    INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "This action is not possible in the vendor's current status."),
    APPLICATION_NOT_EDITABLE(HttpStatus.CONFLICT, "The application can only be changed while more information is requested."),
    SELF_REVIEW_FORBIDDEN(HttpStatus.FORBIDDEN, "You cannot review or verify your own vendor."),
    PAYOUT_ACCOUNT_NOT_VERIFIED(HttpStatus.UNPROCESSABLE_CONTENT, "The vendor needs a verified payout account before approval."),
    VENDOR_NOT_ACTIVE(HttpStatus.CONFLICT, "The vendor is not active."),
    VENDOR_PERMISSION_DENIED(HttpStatus.FORBIDDEN, "You do not have permission to do this for this vendor."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "Team member not found."),
    MEMBER_ALREADY_EXISTS(HttpStatus.CONFLICT, "This person is already a member of the vendor team."),
    STAFF_USER_NOT_FOUND(HttpStatus.UNPROCESSABLE_CONTENT, "No account uses this email; send an invitation instead."),
    STAFF_USER_NOT_ELIGIBLE(HttpStatus.UNPROCESSABLE_CONTENT, "This account cannot be added to a vendor team."),
    OWNER_MEMBERSHIP_LOCKED(HttpStatus.UNPROCESSABLE_CONTENT, "The owner's membership cannot be changed."),
    PERMISSION_NOT_ASSIGNABLE(HttpStatus.UNPROCESSABLE_CONTENT, "This permission is reserved for the owner."),
    PERMISSION_NOT_HELD(HttpStatus.FORBIDDEN, "You can only give, change or take away permissions you hold yourself."),
    OWN_MEMBERSHIP_LOCKED(HttpStatus.UNPROCESSABLE_CONTENT, "You cannot change your own access; ask the store owner."),
    ROLE_NOT_FOUND(HttpStatus.NOT_FOUND, "Role not found."),
    ROLE_NAME_TAKEN(HttpStatus.CONFLICT, "The store already has a role with this name."),
    ROLE_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "A store can have at most 30 roles."),
    ROLE_IN_USE(HttpStatus.CONFLICT, "Team members or open invitations still have this role; take it away from them first."),
    INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND, "This invitation link is not valid."),
    INVITATION_NOT_PENDING(HttpStatus.CONFLICT, "This invitation was already used or withdrawn."),
    INVITATION_EXPIRED(HttpStatus.CONFLICT, "This invitation has expired; ask the store to send a new one."),
    INVITATION_ALREADY_PENDING(HttpStatus.CONFLICT, "This person already has an open invitation; send it again instead."),
    INVITATION_RECENTLY_SENT(HttpStatus.TOO_MANY_REQUESTS, "The invitation was sent less than a minute ago; wait a moment before sending it again."),
    INVITATION_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "A store can have at most 20 open invitations."),
    INVITATION_EMAIL_MISMATCH(HttpStatus.FORBIDDEN, "This invitation was sent to another email address; sign in with that address to accept it."),
    PAYOUT_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "Payout account not found."),
    PAYOUT_ACCOUNT_NOT_PENDING(HttpStatus.CONFLICT, "Only accounts awaiting verification can be verified or rejected.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    VendorErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }
}
