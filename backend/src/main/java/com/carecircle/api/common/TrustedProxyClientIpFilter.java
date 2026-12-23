package com.carecircle.api.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The web app (BFF) calls this API from its own server, so without help every visitor would share the
 * web server's IP for rate limiting and audit. When APP_SECURITY_BFF_PROXY_KEY is set, a request that
 * carries the same key may tell us the visitor's IP. Without the exact key the header is ignored, so a
 * caller cannot fake its IP. Unset (laptop, tests) = always the socket address.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class TrustedProxyClientIpFilter extends OncePerRequestFilter {
    static final String KEY_HEADER = "X-CareCircle-Proxy-Key";
    static final String IP_HEADER = "X-CareCircle-Client-Ip";
    private static final Pattern IP = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");
    private final byte[] key;

    public TrustedProxyClientIpFilter(@Value("${app.security.bff-proxy-key:}") String key) {
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String given = req.getHeader(KEY_HEADER);
        String ip = req.getHeader(IP_HEADER);
        if (key.length >= 32 && given != null && ip != null && IP.matcher(ip).matches()
                && MessageDigest.isEqual(key, given.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(new HttpServletRequestWrapper(req) {
                @Override public String getRemoteAddr() { return ip; }
            }, res);
            return;
        }
        chain.doFilter(req, res);
    }
}
