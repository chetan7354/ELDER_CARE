package com.carecircle.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DeploymentConfigTest {
    private static final String GOOD_JWT = "a-real-random-secret-generated-by-the-host-0123456789";

    @Test
    void pastedProviderUrlBecomesJdbcSettings() {
        Map<String, Object> p = PostgresUrlEnvironmentPostProcessor.convert(
                "postgresql://postgres.abcd:p%40ss%3Aword@aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require");
        assertThat(p).containsEntry("spring.datasource.url",
                        "jdbc:postgresql://aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require")
                .containsEntry("spring.datasource.username", "postgres.abcd")
                .containsEntry("spring.datasource.password", "p@ss:word");
    }

    @Test
    void postgresSchemeWithoutPortOrQueryAndJdbcUrlsAreHandled() {
        assertThat(PostgresUrlEnvironmentPostProcessor.convert("postgres://u:p@db.example.com/app"))
                .containsEntry("spring.datasource.url", "jdbc:postgresql://db.example.com/app");
        assertThat(PostgresUrlEnvironmentPostProcessor.convert("jdbc:postgresql://localhost:5432/eldercare")).isEmpty();
    }

    @Test
    void unencodedSpecialCharactersInThePasswordWork() {
        Map<String, Object> p = PostgresUrlEnvironmentPostProcessor.convert(
                "postgresql://postgres.abcd:Ab@1#x/y?z+w%@aws-1-ap-south-1.pooler.supabase.com:5432/postgres?sslmode=require");
        assertThat(p).containsEntry("spring.datasource.url",
                        "jdbc:postgresql://aws-1-ap-south-1.pooler.supabase.com:5432/postgres?sslmode=require")
                .containsEntry("spring.datasource.username", "postgres.abcd")
                .containsEntry("spring.datasource.password", "Ab@1#x/y?z+w%");
    }

    @Test
    void placeholderLeftInOrMissingHostFailsWithAClearMessage() {
        assertThatThrownBy(() -> PostgresUrlEnvironmentPostProcessor.convert("postgresql://u:p@/postgres"))
                .hasMessageContaining("DATABASE_URL has no valid host");
    }

    @Test
    void publicServerRefusesPasswordsPrintedInTheRepository() {
        assertThatThrownBy(() -> new PublicDeploymentGuard(true, "Pick-A-Local-Pass-42", GOOD_JWT, ""))
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_PASSWORD");
        assertThatThrownBy(() -> new PublicDeploymentGuard(true, "My-Own-Strong-Pass-91", "local-only-change-me-0123456789-abcdefghij", ""))
                .hasMessageContaining("APP_SECURITY_JWT_SECRET");
        assertThatThrownBy(() -> new PublicDeploymentGuard(true, "My-Own-Strong-Pass-91", GOOD_JWT, "short"))
                .hasMessageContaining("APP_SECURITY_BFF_PROXY_KEY");
    }

    @Test
    void laptopAndOwnSecretsAreAccepted() {
        assertThatCode(() -> new PublicDeploymentGuard(false, "Pick-A-Local-Pass-42", "local-only-change-me-0123456789-abcdefghij", ""))
                .doesNotThrowAnyException();
        assertThatCode(() -> new PublicDeploymentGuard(true, "My-Own-Strong-Pass-91", GOOD_JWT, "x".repeat(40)))
                .doesNotThrowAnyException();
    }
}
