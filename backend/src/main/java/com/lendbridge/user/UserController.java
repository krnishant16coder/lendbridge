package com.lendbridge.user;

import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "Authenticated user's own profile")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    @Operation(summary = "Current authenticated user profile")
    public UserDtos.UserResponse me() {
        return userService.getProfile(SecurityUtils.currentUser().id());
    }

    @PatchMapping("/me")
    @Operation(summary = "Update permitted profile details (full name and phone). Email and role cannot be changed.")
    public UserDtos.UserResponse updateMe(@Valid @RequestBody UserDtos.UpdateProfileRequest request) {
        return userService.updateProfile(SecurityUtils.currentUser(), request);
    }
}
