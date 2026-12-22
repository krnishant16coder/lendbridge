package com.lendbridge.settings;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Times;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class SettingsService {

    public record PublicSettings(String organizationName, String currencyCode, String currencySymbol,
                                 int dueSoonDays, int dueReminderDays, String supportEmail, String statementFooter) {
    }

    public record SettingItem(String key, String value, String description, Long updatedBy, LocalDateTime updatedAt) {
    }

    public static final String ORG_NAME = "organization.name";
    public static final String CURRENCY_CODE = "currency.code";
    public static final String CURRENCY_SYMBOL = "currency.symbol";
    public static final String DUE_SOON_DAYS = "due_soon_days";
    public static final String DUE_REMINDER_DAYS = "due_reminder_days";
    public static final String SUPPORT_EMAIL = "support.email";
    public static final String STATEMENT_FOOTER = "statement.footer";

    private final SystemSettingRepository repository;
    private final AuditService auditService;

    public SettingsService(SystemSettingRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public Map<String, String> asMap() {
        Map<String, String> map = new LinkedHashMap<>();
        for (SystemSetting s : repository.findAll()) {
            map.put(s.getSettingKey(), s.getSettingValue());
        }
        return map;
    }

    @Transactional(readOnly = true)
    public String get(String key, String fallback) {
        return repository.findById(key).map(SystemSetting::getSettingValue).orElse(fallback);
    }

    @Transactional(readOnly = true)
    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, String.valueOf(fallback)).trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal getDecimal(String key, BigDecimal fallback) {
        try {
            return new BigDecimal(get(key, fallback.toPlainString()).trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    @Transactional(readOnly = true)
    public String organizationName() {
        return get(ORG_NAME, "LendBridge Financial Services");
    }

    @Transactional(readOnly = true)
    public String currencyCode() {
        return get(CURRENCY_CODE, "INR");
    }

    @Transactional(readOnly = true)
    public String currencySymbol() {
        return get(CURRENCY_SYMBOL, currencyCode());
    }

    @Transactional(readOnly = true)
    public String statementFooter() {
        return get(STATEMENT_FOOTER, "");
    }

    @Transactional(readOnly = true)
    public String supportEmail() {
        return get(SUPPORT_EMAIL, "");
    }

    @Transactional(readOnly = true)
    public int dueSoonDays() {
        return getInt(DUE_SOON_DAYS, 30);
    }

    @Transactional(readOnly = true)
    public int dueReminderDays() {
        return getInt(DUE_REMINDER_DAYS, 7);
    }

    @Transactional(readOnly = true)
    public PublicSettings publicSettings() {
        return new PublicSettings(organizationName(), currencyCode(), currencySymbol(), dueSoonDays(), dueReminderDays(),
                supportEmail(), statementFooter());
    }

    @Transactional(readOnly = true)
    public List<SettingItem> list() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(SystemSetting::getSettingKey))
                .map(s -> new SettingItem(s.getSettingKey(), s.getSettingValue(), s.getDescription(), s.getUpdatedBy(), s.getUpdatedAt()))
                .toList();
    }

    @Transactional
    public List<SettingItem> update(Map<String, String> values, Map<String, String> previous, AuthUser actor) {
        LocalDateTime now = Times.now();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            SystemSetting setting = repository.findById(entry.getKey())
                    .orElseThrow(() -> new IllegalStateException("Missing seeded setting " + entry.getKey()));
            setting.updateValue(entry.getValue(), actor.id(), now);
            repository.save(setting);
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String before = previous.get(entry.getKey());
            if (before != null && !before.equals(entry.getValue())) {
                metadata.put(entry.getKey(), before + " -> " + entry.getValue());
            }
        }
        auditService.log(actor, AuditAction.SETTINGS_UPDATED, "SYSTEM_SETTINGS", null, "System settings updated", metadata);
        return list();
    }
}
