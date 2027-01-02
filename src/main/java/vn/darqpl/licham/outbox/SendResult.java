package vn.darqpl.licham.outbox;

import java.time.Duration;

public record SendResult(boolean ok, boolean quotaExceeded, String error, Duration retryAfter) {

    public SendResult(boolean ok, boolean quotaExceeded, String error) {
        this(ok, quotaExceeded, error, null);
    }

    public static SendResult success() {
        return new SendResult(true, false, null, null);
    }

    public static SendResult failed(String error) {
        return new SendResult(false, false, error, null);
    }

    public static SendResult failed(String error, Duration retryAfter) {
        return new SendResult(false, false, error, retryAfter);
    }

    public static SendResult quotaExceeded(String error) {
        return new SendResult(false, true, error, null);
    }

    public static SendResult quotaExceeded(String error, Duration retryAfter) {
        return new SendResult(false, true, error, retryAfter);
    }
}
