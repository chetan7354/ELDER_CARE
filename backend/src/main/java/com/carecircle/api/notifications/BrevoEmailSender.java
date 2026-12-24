package com.carecircle.api.notifications;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Sends email through Brevo's transactional email API over HTTPS (port 443), which works on hosts that block
 * SMTP ports. Free plan: 300 emails/day. The sender address must be verified in Brevo first.
 * Configured only when BREVO_API_KEY and APP_NOTIFICATIONS_EMAIL_FROM are both set.
 */
@Component
class BrevoEmailSender implements EmailTransport {
    private final String apiKey;
    private final URI endpoint;
    private final NotificationProperties props;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    BrevoEmailSender(@Value("${app.notifications.brevo.api-key:}") String apiKey,
                     @Value("${app.notifications.brevo.base-url:https://api.brevo.com}") String baseUrl,
                     NotificationProperties props, ObjectMapper json) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/v3/smtp/email");
        this.props = props;
        this.json = json;
    }

    @Override
    public String name() {
        return "brevo";
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty() && props.emailFrom() != null && !props.emailFrom().isBlank();
    }

    @Override
    public void send(String to, String subject, String body) throws Exception {
        String payload = json.writeValueAsString(Map.of(
                "sender", Map.of("name", "CareCircle", "email", props.emailFrom()),
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                "textContent", body));
        HttpRequest req = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(15))
                .header("api-key", apiKey)
                .header("content-type", "application/json")
                .header("accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            // Brevo's error body has a code and message (e.g. unverified sender); it never echoes the API key.
            String detail = res.body() == null ? "" : res.body();
            if (detail.length() > 300) detail = detail.substring(0, 300);
            throw new IllegalStateException("Brevo rejected the email: HTTP " + res.statusCode() + " " + detail);
        }
    }
}
