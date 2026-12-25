package com.carecircle.api.identity;

import com.carecircle.api.common.Phone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @Pattern(regexp = Phone.E164, message = "must be in international format, e.g. +919876543210") String phone,
            @NotBlank @Size(max = 128) String password,
            @Pattern(regexp = "en|hi") String preferredLanguage) {}

    /** Responder sign-up. Phone is required: the care team must be able to call a responder on a visit. */
    public record RegisterResponderRequest(
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = Phone.E164, message = "must be in international format, e.g. +919876543210") String phone,
            @NotBlank @Size(max = 128) String password,
            @NotBlank @Size(max = 100) String city,
            /** PERSON (default) or HOSPITAL (a hospital or ambulance desk; organisationName required). */
            @Pattern(regexp = "PERSON|HOSPITAL") String kind,
            @Size(max = 200) String organisationName,
            Boolean hasVehicle) {}

    public record LoginRequest(@NotBlank @Size(max = 254) String identifier, @NotBlank @Size(max = 128) String password) {}

    public record PasswordResetRequest(@NotBlank @jakarta.validation.constraints.Email @Size(max = 254) String email) {}

    public record PasswordResetConfirm(@NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 128) String newPassword) {}

    public record PasswordResetAvailability(boolean emailAvailable) {}

    public record RefreshRequest(@NotBlank @Size(max = 200) String refreshToken) {}

    public record TokenResponse(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
                                Instant refreshTokenExpiresAt, MeResponse user) {}

    public record MeResponse(UUID id, String fullName, String email, String phone, Role role,
                             Set<StaffPermission> staffPermissions, String preferredLanguage) {
        public static MeResponse of(User u) {
            return new MeResponse(u.getId(), u.getFullName(), u.getEmail(), u.getPhoneE164(), u.getRole(),
                    u.permissions(), u.getPreferredLanguage());
        }
    }
}
