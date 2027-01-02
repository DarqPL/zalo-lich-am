package vn.darqpl.licham.zalo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.darqpl.licham.config.AppProperties;
import vn.darqpl.licham.outbox.MessageSender;
import vn.darqpl.licham.outbox.SendResult;

/**
 * Thin client for the official Zalo Bot API: POST {base}/bot{token}/sendMessage.
 *
 * <p>When no token is configured the client runs in dry-run mode: messages are logged and reported as
 * delivered, so the whole flow can be exercised locally without a Zalo bot.</p>
 */
@Component
public class ZaloBotClient implements MessageSender {

    private static final Logger log = LoggerFactory.getLogger(ZaloBotClient.class);

    private final AppProperties properties;
    private final Clock clock;
    private final RestClient restClient;

    public ZaloBotClient(AppProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    @Override
    public SendResult sendText(String chatId, String text) {
        String token = properties.getZalo().getToken();
        if (!StringUtils.hasText(token)) {
            log.info("[zalo:dry-run] chatId={} text={}", chatId, abbreviate(text));
            return SendResult.success();
        }
        String url = properties.getZalo().getBaseUrl() + "/bot" + token + "/sendMessage";
        try {
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", chatId, "text", text))
                    .retrieve()
                    .toBodilessEntity();
            return SendResult.success();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            String body = abbreviate(ex.getResponseBodyAsString());
            HttpHeaders headers = ex.getResponseHeaders();
            String retryAfterHeader = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
            Duration retryAfter = parseRetryAfter(retryAfterHeader, clock.instant());
            if (status == 429) {
                return SendResult.quotaExceeded("HTTP 429: " + body, retryAfter);
            }
            return SendResult.failed("HTTP " + status + ": " + body, retryAfter);
        } catch (RestClientException ex) {
            return SendResult.failed(ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    /**
     * Parses a {@code Retry-After} header value, which may be either delta-seconds or an HTTP-date.
     *
     * @return the delay to wait, or {@code null} when the header is absent or invalid
     */
    static Duration parseRetryAfter(String header, Instant now) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String value = header.strip();
        try {
            long seconds = Long.parseLong(value);
            return seconds < 0 ? null : Duration.ofSeconds(seconds);
        } catch (NumberFormatException ignored) {
            // Fall through to HTTP-date parsing.
        }
        try {
            Instant retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            Duration delay = Duration.between(now, retryAt);
            return delay.isNegative() ? Duration.ZERO : delay;
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String singleLine = value.replace('\n', ' ');
        return singleLine.length() <= 200 ? singleLine : singleLine.substring(0, 200) + "...";
    }
}
