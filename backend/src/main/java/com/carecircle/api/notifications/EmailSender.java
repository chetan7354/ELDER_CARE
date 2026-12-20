package com.carecircle.api.notifications;

/** Sends one plain-text email. Implementations throw on failure so the job can retry. */
public interface EmailSender {
    /** False when no email provider is configured; nothing is sent and nothing may be reported as sent. */
    boolean isConfigured();

    void send(String to, String subject, String body) throws Exception;
}
