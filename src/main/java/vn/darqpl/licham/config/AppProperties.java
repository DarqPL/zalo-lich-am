package vn.darqpl.licham.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings under the {@code app.*} prefix (see application.yml).
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** Timezone used for every calendar and scheduling decision. */
    private String timezone = "Asia/Ho_Chi_Minh";

    private final Zalo zalo = new Zalo();
    private final Quota quota = new Quota();
    private final Outbox outbox = new Outbox();
    private final Reminder reminder = new Reminder();

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public Zalo getZalo() {
        return zalo;
    }

    public Quota getQuota() {
        return quota;
    }

    public Outbox getOutbox() {
        return outbox;
    }

    public Reminder getReminder() {
        return reminder;
    }

    public static class Zalo {
        /** Zalo Bot API base URL. */
        private String baseUrl = "https://bot-api.zaloplatforms.com";
        /** Bot token from Zalo Bot Creator. Empty token = dry-run mode (messages are logged only). */
        private String token = "";
        /** Secret token registered with setWebhook and sent back in X-Bot-Api-Secret-Token. */
        private String webhookSecret = "";

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }
    }

    public static class Quota {
        /** Zalo Basic plan allows 3,000 outgoing messages per bot per month. */
        private int monthlyMessageLimit = 3000;

        public int getMonthlyMessageLimit() {
            return monthlyMessageLimit;
        }

        public void setMonthlyMessageLimit(int monthlyMessageLimit) {
            this.monthlyMessageLimit = monthlyMessageLimit;
        }
    }

    public static class Outbox {
        /** Delay between outbox polls, in milliseconds. */
        private long pollIntervalMs = 2000;
        /** Maximum messages handled per poll cycle. */
        private int batchSize = 20;
        /** A message is marked DEAD after this many failed attempts. */
        private int maxAttempts = 6;

        public long getPollIntervalMs() {
            return pollIntervalMs;
        }

        public void setPollIntervalMs(long pollIntervalMs) {
            this.pollIntervalMs = pollIntervalMs;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }
    }

    public static class Reminder {
        /** Cron for the daily reminder scan. Defaults to 07:00 Vietnam time. */
        private String cron = "0 0 7 * * *";

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }
    }
}
