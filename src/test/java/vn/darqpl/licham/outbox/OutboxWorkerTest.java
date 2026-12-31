package vn.darqpl.licham.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OutboxWorkerTest {

    @Test
    void backoffGrowsWithAttempts() {
        assertThat(OutboxWorker.backoff(1, false)).isEqualTo(Duration.ofMinutes(1));
        assertThat(OutboxWorker.backoff(2, false)).isEqualTo(Duration.ofMinutes(5));
        assertThat(OutboxWorker.backoff(3, false)).isEqualTo(Duration.ofMinutes(15));
        assertThat(OutboxWorker.backoff(4, false)).isEqualTo(Duration.ofHours(1));
        assertThat(OutboxWorker.backoff(5, false)).isEqualTo(Duration.ofHours(6));
    }

    @Test
    void quotaExceededWaitsAtLeastAnHour() {
        assertThat(OutboxWorker.backoff(1, true)).isEqualTo(Duration.ofHours(1));
        assertThat(OutboxWorker.backoff(2, true)).isEqualTo(Duration.ofHours(1));
        assertThat(OutboxWorker.backoff(5, true)).isEqualTo(Duration.ofHours(6));
    }
}
