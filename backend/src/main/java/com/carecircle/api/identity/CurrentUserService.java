package com.carecircle.api.identity;

import com.carecircle.api.common.ApiException;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Resolves the authenticated user from the database on every request, so suspensions and deletions
 * take effect immediately instead of waiting for the access token to expire.
 */
@Service
public class CurrentUserService {
    private final UserRepository users;

    public CurrentUserService(UserRepository users) {
        this.users = users;
    }

    public User require() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) {
            throw ApiException.unauthorized("Not signed in");
        }
        UUID id;
        try {
            id = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException e) {
            throw ApiException.unauthorized("Invalid token");
        }
        User u = users.findById(id).orElseThrow(() -> ApiException.unauthorized("Account not found"));
        if (!u.isActive()) {
            throw ApiException.unauthorized("Account is not active");
        }
        return u;
    }
}
