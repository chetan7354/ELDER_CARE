package com.carecircle.api.notifications;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Any SMTP server works (a free Gmail account with an app password is enough for testing).
 * Configured only when SMTP_HOST and APP_NOTIFICATIONS_EMAIL_FROM are both set.
 * Note: some hosts (e.g. Render's free plan) block outbound SMTP ports; use {@link BrevoEmailSender} there.
 */
@Component
class SmtpEmailSender implements EmailTransport {
    private final ObjectProvider<JavaMailSender> mail;
    private final String host;
    private final NotificationProperties props;

    public SmtpEmailSender(ObjectProvider<JavaMailSender> mail, @Value("${spring.mail.host:}") String host, NotificationProperties props) {
        this.mail = mail;
        this.host = host;
        this.props = props;
    }

    @Override
    public String name() {
        return "smtp";
    }

    @Override
    public boolean isConfigured() {
        return host != null && !host.isBlank() && props.emailFrom() != null && !props.emailFrom().isBlank()
                && mail.getIfAvailable() != null;
    }

    @Override
    public void send(String to, String subject, String body) {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(props.emailFrom());
        m.setTo(to);
        m.setSubject(subject);
        m.setText(body);
        mail.getObject().send(m);
    }
}
