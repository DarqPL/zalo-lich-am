package vn.darqpl.licham.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import vn.darqpl.licham.bot.WebhookService;
import vn.darqpl.licham.config.AppProperties;

/**
 * Receives Zalo Bot Platform webhook events.
 *
 * <p>Zalo sends POST requests with the header {@code X-Bot-Api-Secret-Token} carrying the
 * {@code secret_token} configured through setWebhook. The comparison is constant-time.</p>
 */
@RestController
public class ZaloWebhookController {

    private static final Logger log = LoggerFactory.getLogger(ZaloWebhookController.class);
    static final String SECRET_HEADER = "X-Bot-Api-Secret-Token";

    private final AppProperties properties;
    private final WebhookService webhookService;

    public ZaloWebhookController(AppProperties properties, WebhookService webhookService) {
        this.properties = properties;
        this.webhookService = webhookService;
    }

    @PostMapping(path = "/webhooks/zalo", produces = "application/json")
    public ResponseEntity<Map<String, Object>> receive(
            @RequestHeader(value = SECRET_HEADER, required = false) String secretToken,
            @RequestBody(required = false) Map<String, Object> payload) {

        if (!isAuthorized(secretToken)) {
            log.warn("Rejected webhook request with an invalid {}", SECRET_HEADER);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("ok", false));
        }
        if (payload == null || payload.isEmpty()) {
            // Verification / connectivity ping from setWebhook.testWebhook
            return ResponseEntity.ok(Map.of("ok", true));
        }
        webhookService.handle(payload);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    private boolean isAuthorized(String providedSecret) {
        String expectedSecret = properties.getZalo().getWebhookSecret();
        if (!StringUtils.hasText(expectedSecret)) {
            // Local development only: without a configured secret every request is accepted.
            return true;
        }
        if (providedSecret == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedSecret.getBytes(StandardCharsets.UTF_8),
                providedSecret.getBytes(StandardCharsets.UTF_8));
    }
}
