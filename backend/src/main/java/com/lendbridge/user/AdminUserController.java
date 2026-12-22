package com.lendbridge.user;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.role.RoleName;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/users")
@Tag(name = "Admin - Users", description = "User management (ADMIN only)")
public class AdminUserController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "fullName", "email", "status", "lastLoginAt");

    private final UserService userService;

    public AdminUserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @Operation(summary = "List users with optional role, status and text filters")
    public PageResponse<UserDtos.UserResponse> list(
            @RequestParam(required = false) RoleName role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return userService.list(role, status, q, ApiException.pageable(page, size, sort, SORTABLE, "createdAt,asc"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a single user")
    public UserDtos.UserResponse get(@PathVariable Long id) {
        return userService.getById(id);
    }

    @PatchMapping("/{id}/activate")
    @Operation(summary = "Activate a user")
    public UserDtos.UserResponse activate(@PathVariable Long id) {
        return userService.setStatus(id, true, SecurityUtils.currentUser());
    }

    @PatchMapping("/{id}/deactivate")
    @Operation(summary = "Deactivate a user (revokes all refresh tokens immediately)")
    public UserDtos.UserResponse deactivate(@PathVariable Long id) {
        return userService.setStatus(id, false, SecurityUtils.currentUser());
    }
}
