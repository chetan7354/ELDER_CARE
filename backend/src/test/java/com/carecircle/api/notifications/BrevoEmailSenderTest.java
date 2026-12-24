package com.carecircle.api.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Talks to a local fake of Brevo's API; no real network or API key is used. */
class BrevoEmailSenderTest {
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> keyHeader = new AtomicReference<>();
    private volatile int status = 201;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", ex -> {
            keyHeader.set(ex.getRequestHeaders().getFirst("api-key"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = (status == 201 ? "{\"messageId\":\"<m1@relay>\"}"
                    : "{\"code\":\"unauthorized\",\"message\":\"sender not valid\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private BrevoEmailSender sender(String key, String from) {
        return new BrevoEmailSender(key, baseUrl, new NotificationProperties(from, null), json);
    }

    @Test
    void sendsThePlainTextEmailWithTheApiKeyHeader() throws Exception {
        sender("test-key", "care@example.com").send("son@example.com", "Reset your password", "Open this link");

        assertThat(keyHeader.get()).isEqualTo("test-key");
        JsonNode sent = json.readTree(body.get());
        assertThat(sent.get("sender").get("email").asString()).isEqualTo("care@example.com");
        assertThat(sent.get("to").get(0).get("email").asString()).isEqualTo("son@example.com");
        assertThat(sent.get("subject").asString()).isEqualTo("Reset your password");
        assertThat(sent.get("textContent").asString()).isEqualTo("Open this link");
    }

    @Test
    void aRejectedEmailThrowsSoItIsNeverReportedAsSent() {
        status = 400;
        assertThatThrownBy(() -> sender("test-key", "care@example.com").send("a@example.com", "s", "b"))
                .hasMessageContaining("HTTP 400").hasMessageContaining("sender not valid")
                .hasMessageNotContaining("test-key");
    }

    @Test
    void needsBothTheKeyAndASenderAddress() {
        assertThat(sender("", "care@example.com").isConfigured()).isFalse();
        assertThat(sender("test-key", "").isConfigured()).isFalse();
        assertThat(sender("  test-key ", "care@example.com").isConfigured()).isTrue();
    }

    @Test
    void routingPrefersBrevoOverSmtpAndReportsNothingConfigured() throws Exception {
        EmailTransport smtp = new FakeTransport("smtp", true);
        RoutingEmailSender both = new RoutingEmailSender(List.of(smtp, sender("test-key", "care@example.com")));
        assertThat(both.active()).map(EmailTransport::name).contains("brevo");
        both.send("a@example.com", "s", "b");
        assertThat(body.get()).isNotNull();

        RoutingEmailSender smtpOnly = new RoutingEmailSender(List.of(smtp, sender("", "care@example.com")));
        assertThat(smtpOnly.active()).map(EmailTransport::name).contains("smtp");

        RoutingEmailSender none = new RoutingEmailSender(List.of(new FakeTransport("smtp", false), sender("", "")));
        assertThat(none.isConfigured()).isFalse();
        assertThatThrownBy(() -> none.send("a@example.com", "s", "b")).hasMessageContaining("No email provider");
    }

    private record FakeTransport(String name, boolean isConfigured) implements EmailTransport {
        @Override
        public void send(String to, String subject, String body) {}
    }
}
