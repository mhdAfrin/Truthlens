package lk.truthlens.verification;

final class VerificationFailure extends RuntimeException {
    private final boolean rateLimited;

    VerificationFailure(String message) {
        this(message, false);
    }

    VerificationFailure(String message, boolean rateLimited) {
        super(message);
        this.rateLimited = rateLimited;
    }

    boolean rateLimited() {
        return rateLimited;
    }
}
