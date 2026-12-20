package com.carecircle.api.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Client address for audit and rate limiting. We rely on the servlet container's remote address;
 * behind a load balancer, enable server.forward-headers-strategy=native so only the trusted proxy's
 * X-Forwarded-For is honoured (see DEPLOYMENT.md). We never parse X-Forwarded-For ourselves.
 */
public final class ClientInfo {
    private ClientInfo() {}

    public static String ip() {
        HttpServletRequest req = current();
        return req == null ? null : req.getRemoteAddr();
    }

    public static String userAgent() {
        HttpServletRequest req = current();
        if (req == null) return null;
        String ua = req.getHeader("User-Agent");
        return ua == null ? null : ua.substring(0, Math.min(ua.length(), 300));
    }

    private static HttpServletRequest current() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes s ? s.getRequest() : null;
    }
}
