package ci.architectjuniors.kobapay.common.security;

import java.util.regex.Pattern;

/**
 * End user at the origin of a message, as announced by the sender in the {@code X-User-Id} header.
 *
 * <p>The consumer authenticates the SENDER (a service account, through its JWT), not this user: the value is
 * trusted only because the sender is trusted. It is stored in {@code Authentication#getDetails()} for the time of the
 * message handling, and used for audit purposes only (never to grant access).
 *
 * @param userId KobaPay user id of the person whose HTTP request started the flow
 */
public record MessageOrigin(String userId) {

    /** Header that carries the user id from one service to the next. */
    public static final String HEADER = "X-User-Id";

    // The id comes from a header: refuse anything that could pollute the logs or the audit columns
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9@._-]{1,100}");

    public MessageOrigin {
        if (userId == null || !SAFE_ID.matcher(userId).matches()) {
            throw new IllegalArgumentException("Invalid origin user id");
        }
    }

    /** @return {@code true} if the value can be used as an origin user id */
    public static boolean isValid(String value) {
        return value != null && SAFE_ID.matcher(value).matches();
    }
}
