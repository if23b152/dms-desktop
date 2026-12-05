package dms.desktop.core;

/** The DMS could not be reached or answered with an unexpected error. */
public class DmsException extends Exception {

    public DmsException(String message) {
        super(message);
    }

    public DmsException(String message, Throwable cause) {
        super(message, cause);
    }

    /** The requested document or comment does not exist (any more) or is not accessible. */
    public static final class NotFound extends DmsException {
        public NotFound() {
            super("The document was not found in the DMS.");
        }
    }

    /** The access token is missing, invalid, expired or revoked. */
    public static final class Unauthorized extends DmsException {
        public Unauthorized() {
            super("The access token was rejected – create a new one in the DMS.");
        }
    }
}
