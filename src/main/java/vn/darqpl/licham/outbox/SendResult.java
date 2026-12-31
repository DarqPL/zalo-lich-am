package vn.darqpl.licham.outbox;

public record SendResult(boolean ok, boolean quotaExceeded, String error) {

    public static SendResult success() {
        return new SendResult(true, false, null);
    }

    public static SendResult failed(String error) {
        return new SendResult(false, false, error);
    }

    public static SendResult quotaExceeded(String error) {
        return new SendResult(false, true, error);
    }
}
