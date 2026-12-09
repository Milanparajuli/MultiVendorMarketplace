package com.multivendor.marketplace.shared.kernel.error;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks error codes against the platform conventions (see {@link com.multivendor.marketplace.shared.kernel.api.ApiMessages}).
 * Every service runs it in a unit test over {@link CommonErrorCode} plus its own codes, so a badly worded or
 * duplicated code fails the build instead of reaching users.
 */
public final class ErrorCodeRules {

    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{2,59}$");
    private static final List<String> FORBIDDEN_WORDS = List.of("exception", "null", "sql", "stack", "java", "{", "}");

    private ErrorCodeRules() {
    }

    public static List<String> violations(ErrorCode... codes) {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ErrorCode code : codes) {
            String name = code.code();
            if (!CODE.matcher(name).matches()) {
                problems.add(name + ": code must be UPPER_SNAKE_CASE");
            }
            if (!seen.add(name)) {
                problems.add(name + ": duplicated code");
            }
            String message = code.defaultMessage();
            if (message == null || message.isBlank() || message.length() > 200) {
                problems.add(name + ": message must be 1-200 characters");
                continue;
            }
            if (!Character.isUpperCase(message.charAt(0)) || !message.endsWith(".")) {
                problems.add(name + ": message must be a sentence starting with a capital letter and ending with a period");
            }
            String lower = message.toLowerCase(Locale.ROOT);
            FORBIDDEN_WORDS.stream().filter(lower::contains).forEach(w -> problems.add(name + ": message must not contain '" + w + "'"));
            if (code.httpStatus().is5xxServerError() && !(code instanceof CommonErrorCode)) {
                problems.add(name + ": services must not define 5xx codes; throw a CommonErrorCode instead");
            }
        }
        return problems;
    }

    public static void verify(ErrorCode... codes) {
        List<String> problems = violations(codes);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Error code convention violations:\n  " + String.join("\n  ", problems));
        }
    }
}
