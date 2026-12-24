package com.carecircle.api.notifications;

/** One way of delivering email (SMTP, an HTTPS email API, ...). {@link RoutingEmailSender} picks the first configured one. */
interface EmailTransport {
    String name();

    boolean isConfigured();

    void send(String to, String subject, String body) throws Exception;
}
