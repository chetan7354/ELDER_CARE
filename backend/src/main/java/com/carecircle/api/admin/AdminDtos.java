package com.carecircle.api.admin;

import com.carecircle.api.common.Phone;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Set;

public final class AdminDtos {
    private AdminDtos() {}

    public record CreateStaffRequest(
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @Pattern(regexp = Phone.E164) String phone,
            @NotBlank @Size(max = 128) String password,
            @NotNull Role role,
            Set<StaffPermission> permissions) {}

    public record UpdateUserStatusRequest(@NotBlank @Pattern(regexp = "ACTIVE|SUSPENDED") String status,
                                          @NotBlank @Size(max = 500) String reason) {}

    public record UpdatePermissionsRequest(@NotNull Set<StaffPermission> permissions) {}
}
