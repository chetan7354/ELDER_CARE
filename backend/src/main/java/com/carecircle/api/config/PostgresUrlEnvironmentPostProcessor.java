package com.carecircle.api.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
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

    static Map<String, Object> convert(String raw) {
        Map<String, Object> out = new HashMap<>();
        if (!raw.startsWith("postgres://") && !raw.startsWith("postgresql://")) return out;
        URI u = URI.create(raw);
        String port = u.getPort() > 0 ? ":" + u.getPort() : "";
        String query = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
        out.put("spring.datasource.url", "jdbc:postgresql://" + u.getHost() + port + u.getRawPath() + query);
        String userInfo = u.getRawUserInfo();
        if (userInfo != null) {
            int i = userInfo.indexOf(':');
            String user = i < 0 ? userInfo : userInfo.substring(0, i);
            out.put("spring.datasource.username", URLDecoder.decode(user, StandardCharsets.UTF_8));
            if (i >= 0) out.put("spring.datasource.password", URLDecoder.decode(userInfo.substring(i + 1), StandardCharsets.UTF_8));
        }
        return out;
    }

    @Override
    public int getOrder() { return Ordered.LOWEST_PRECEDENCE; }
}
