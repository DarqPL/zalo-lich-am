package vn.darqpl.licham.zalo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ZaloBotClientTest {

    private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");

    @Test
    void parsesRetryAfterDeltaSeconds() {
        assertThat(ZaloBotClient.parseRetryAfter("120", NOW)).isEqualTo(Duration.ofSeconds(120));
        assertThat(ZaloBotClient.parseRetryAfter(" 0 ", NOW)).isEqualTo(Duration.ZERO);
    }

    @Test
    void parsesRetryAfterHttpDate() {
        assertThat(ZaloBotClient.parseRetryAfter("Sat, 02 Jan 2027 12:00:00 GMT", NOW))
                .isEqualTo(Duration.ofHours(2));
        assertThat(ZaloBotClient.parseRetryAfter("Sat, 02 Jan 2027 09:00:00 GMT", NOW))
                .isEqualTo(Duration.ZERO);
    }

    @Test
    void returnsNullForMissingOrInvalidRetryAfter() {
        assertThat(ZaloBotClient.parseRetryAfter(null, NOW)).isNull();
        assertThat(ZaloBotClient.parseRetryAfter("  ", NOW)).isNull();
        assertThat(ZaloBotClient.parseRetryAfter("-5", NOW)).isNull();
        assertThat(ZaloBotClient.parseRetryAfter("soon", NOW)).isNull();
    }
}
