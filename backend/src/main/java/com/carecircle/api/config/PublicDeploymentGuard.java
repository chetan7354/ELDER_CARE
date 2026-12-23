package com.carecircle.api.config;

import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * APP_PUBLIC_DEPLOYMENT=true marks a server that anyone on the internet can reach (e.g. the free online
 * test site). There we refuse to start with any value that is printed in this repository's docs or
 * examples, because the repository is public and anyone could sign in with them.
 */
@Component
public class PublicDeploymentGuard {
    /** Values published in .env.example, README, TESTING.md or CI. Never acceptable on a public server. */
    static final Set<String> DOCUMENTED_SECRETS = Set.of(
            "Pick-A-Local-Pass-42", "Admin-Pass-2026x",
            "local-only-change-me-0123456789-abcdefghij", "local-only-db-password");

    private final boolean isPublic;
    private final String adminPassword;
    private final String jwtSecret;
    private final String proxyKey;

    public PublicDeploymentGuard(@Value("${app.public-deployment:false}") boolean isPublic,
                                 @Value("${app.bootstrap-admin.password:}") String adminPassword,
                                 @Value("${app.security.jwt-secret:}") String jwtSecret,
                                 @Value("${app.security.bff-proxy-key:}") String proxyKey) {
        this.isPublic = isPublic;
        this.adminPassword = adminPassword;
        this.jwtSecret = jwtSecret;
        this.proxyKey = proxyKey;
        check();
    }

    void check() {
        if (!isPublic) return;
        if (DOCUMENTED_SECRETS.contains(adminPassword.trim()))
            throw new IllegalStateException("APP_BOOTSTRAP_ADMIN_PASSWORD is a value published in this repository. Choose your own.");
        if (DOCUMENTED_SECRETS.contains(jwtSecret.trim()) || jwtSecret.startsWith("local-only"))
            throw new IllegalStateException("APP_SECURITY_JWT_SECRET is the example value. Generate a random one.");
        if (!proxyKey.isBlank() && proxyKey.length() < 32)
            throw new IllegalStateException("APP_SECURITY_BFF_PROXY_KEY must be at least 32 characters.");
    }
}
