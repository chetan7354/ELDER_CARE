package com.carecircle.api.identity;

import com.carecircle.api.identity.AuthDtos.LoginRequest;
import com.carecircle.api.identity.AuthDtos.MeResponse;
import com.carecircle.api.identity.AuthDtos.RefreshRequest;
import com.carecircle.api.identity.AuthDtos.RegisterRequest;
import com.carecircle.api.identity.AuthDtos.RegisterResponderRequest;
import com.carecircle.api.identity.AuthDtos.TokenResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final AuthService auth;
    private final CurrentUserService current;

    public AuthController(AuthService auth, CurrentUserService current) {
        this.auth = auth;
        this.current = current;
    }

    @PostMapping("/auth/register-responder")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse registerResponder(@Valid @RequestBody RegisterResponderRequest req) {
        return auth.registerResponder(req);
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse register(@Valid @RequestBody RegisterRequest req) {
        return auth.register(req);
    }

    @PostMapping("/auth/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    @PostMapping("/auth/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return auth.refresh(req.refreshToken());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest req) {
        auth.logout(req.refreshToken());
    }

    @GetMapping("/me")
    public MeResponse me() {
        return MeResponse.of(current.require());
    }
}
