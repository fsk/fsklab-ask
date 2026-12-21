package codes.fsk.ask.mail;

public record EmailDeliveryResult(Outcome outcome, String errorCode) {

    public enum Outcome {
        SENT,
        REJECTED,
        RATE_LIMITED,
        QUOTA_EXHAUSTED,
        SERVER_ERROR,
        TIMEOUT,
        CONNECTION_FAILED,
        DISABLED
    }

    public boolean retryableWithoutDuplicateRisk() {
        return outcome == Outcome.RATE_LIMITED || outcome == Outcome.CONNECTION_FAILED;
    }
}
