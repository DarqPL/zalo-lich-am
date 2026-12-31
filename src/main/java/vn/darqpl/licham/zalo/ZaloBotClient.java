package vn.darqpl.licham.zalo;

import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private final RestClient restClient;

    public ZaloBotClient(AppProperties properties) {
        this.properties = properties;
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
            if (status == 429) {
                return SendResult.quotaExceeded("HTTP 429: " + body);
            }
            return SendResult.failed("HTTP " + status + ": " + body);
        } catch (RestClientException ex) {
            return SendResult.failed(ex.getClass().getSimpleName() + ": " + ex.getMessage());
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
