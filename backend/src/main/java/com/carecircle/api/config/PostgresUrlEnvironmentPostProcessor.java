package com.carecircle.api.config;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Lets DATABASE_URL be the "postgresql://user:password@host:port/db?sslmode=require" string that hosted
 * Postgres providers (Supabase, Neon, Render) show, so it can be pasted as-is. A jdbc: URL is left alone.
 */
public class PostgresUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        String raw = env.getProperty("DATABASE_URL");
        if (raw == null) return;
        Map<String, Object> props = convert(raw.trim());
        if (!props.isEmpty()) env.getPropertySources().addFirst(new MapPropertySource("databaseUrl", props));
    }

    private static final Pattern PERCENT_ENCODED = Pattern.compile("%[0-9A-Fa-f]{2}");

    /**
     * Parsed by hand rather than with java.net.URI: provider passwords often contain characters such as
     * '@', '#', '/' or '?' that are not percent-encoded, which makes URI report a null host. The host never
     * contains '@', so everything before the last '@' is user:password.
     */
    static Map<String, Object> convert(String raw) {
        Map<String, Object> out = new HashMap<>();
        int scheme = raw.indexOf("://");
        if (scheme < 0) return out;
        String prefix = raw.substring(0, scheme);
        if (!prefix.equals("postgres") && !prefix.equals("postgresql")) return out;
        String rest = raw.substring(scheme + 3);
        int at = rest.lastIndexOf('@');
        String userInfo = at < 0 ? null : rest.substring(0, at);
        String hostPart = at < 0 ? rest : rest.substring(at + 1);
        String host = hostPart.split("[/?]", 2)[0];
        if (host.isBlank() || host.contains("[") || host.contains(" ")) {
            throw new IllegalStateException("DATABASE_URL has no valid host. Expected postgresql://user:password@host:port/database");
        }
        out.put("spring.datasource.url", "jdbc:postgresql://" + hostPart);
        if (userInfo != null) {
            int i = userInfo.indexOf(':');
            String user = i < 0 ? userInfo : userInfo.substring(0, i);
            out.put("spring.datasource.username", decode(user));
            if (i >= 0) out.put("spring.datasource.password", decode(userInfo.substring(i + 1)));
        }
        return out;
    }

    /** Decodes %XX only when the value is properly percent-encoded; a raw '%' or '+' is kept as typed. */
    private static String decode(String v) {
        if (!PERCENT_ENCODED.matcher(v).find()) return v;
        String check = PERCENT_ENCODED.matcher(v).replaceAll("");
        if (check.contains("%")) return v;
        return URLDecoder.decode(v.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    @Override
    public int getOrder() { return Ordered.LOWEST_PRECEDENCE; }
}
