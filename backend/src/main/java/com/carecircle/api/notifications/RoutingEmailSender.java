package com.carecircle.api.notifications;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

/**
 * The only {@link EmailSender} bean. Uses the first configured transport: Brevo (HTTPS) before SMTP, because
 * HTTPS works on hosts that block SMTP ports. If none is configured, nothing is sent or reported as sent.
 */
@Component
public class RoutingEmailSender implements EmailSender {
    private final List<EmailTransport> transports;

    RoutingEmailSender(List<EmailTransport> transports) {
        this.transports = transports.stream()
                .sorted(Comparator.comparingInt(t -> "brevo".equals(t.name()) ? 0 : 1))
                .toList();
    }

    Optional<EmailTransport> active() {
        return transports.stream().filter(EmailTransport::isConfigured).findFirst();
    }

    @Override
    public boolean isConfigured() {
        return active().isPresent();
    }

    @Override
    public void send(String to, String subject, String body) throws Exception {
        EmailTransport t = active().orElseThrow(() -> new IllegalStateException("No email provider is configured"));
        t.send(to, subject, body);
    }
}
