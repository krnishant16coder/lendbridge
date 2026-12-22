package com.lendbridge.settings;

import com.lendbridge.auth.AuthUser;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Settings", description = "Public display settings and admin-managed system settings")
public class SettingsController {

    public record UpdateSettingsRequest(
            @NotBlank(message = "Organization name is required") @Size(max = 150) String organizationName,
            @NotBlank(message = "Currency code is required") @Pattern(regexp = "^[A-Z]{3}$", message = "Currency code must be a 3-letter ISO code") String currencyCode,
            @NotBlank(message = "Currency symbol is required") @Size(max = 8) String currencySymbol,
            @NotNull(message = "Due soon days is required") @Min(value = 1, message = "Must be at least 1 day") @Max(value = 180, message = "Must be at most 180 days") Integer dueSoonDays,
            @NotNull(message = "Due reminder days is required") @Min(value = 1, message = "Must be at least 1 day") @Max(value = 60, message = "Must be at most 60 days") Integer dueReminderDays,
            @NotBlank(message = "Support email is required") @Pattern(regexp = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", message = "Support email must be valid") @Size(max = 150) String supportEmail,
            @NotBlank(message = "Statement footer is required") @Size(max = 500) String statementFooter
    ) {
    }

    private final SettingsService settingsService;

    public SettingsController(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping("/settings/public")
    @Operation(summary = "Public display settings (organization, currency, due windows)")
    public SettingsService.PublicSettings publicSettings() {
        return settingsService.publicSettings();
    }

    @GetMapping("/admin/settings")
    @Operation(summary = "List all system settings (ADMIN only)")
    public List<SettingsService.SettingItem> list() {
        return settingsService.list();
    }

    @PutMapping("/admin/settings")
    @Operation(summary = "Update system settings (ADMIN only)")
    public List<SettingsService.SettingItem> update(@Valid @RequestBody UpdateSettingsRequest request) {
        AuthUser actor = SecurityUtils.currentUser();
        Map<String, String> values = new LinkedHashMap<>();
        values.put(SettingsService.ORG_NAME, request.organizationName().trim());
        values.put(SettingsService.CURRENCY_CODE, request.currencyCode().trim().toUpperCase());
        values.put(SettingsService.CURRENCY_SYMBOL, request.currencySymbol().trim());
        values.put(SettingsService.DUE_SOON_DAYS, String.valueOf(request.dueSoonDays()));
        values.put(SettingsService.DUE_REMINDER_DAYS, String.valueOf(request.dueReminderDays()));
        values.put(SettingsService.SUPPORT_EMAIL, request.supportEmail().trim());
        values.put(SettingsService.STATEMENT_FOOTER, request.statementFooter().trim());
        return settingsService.update(values, settingsService.asMap(), actor);
    }
}
