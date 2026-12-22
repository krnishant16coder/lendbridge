package com.lendbridge.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "system_settings")
public class SystemSetting {

    @Id
    @Column(name = "setting_key", length = 100, nullable = false)
    private String settingKey;

    @Column(name = "setting_value", length = 1000, nullable = false)
    private String settingValue;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected SystemSetting() {
    }

    public String getSettingKey() { return settingKey; }
    public String getSettingValue() { return settingValue; }
    public String getDescription() { return description; }
    public Long getUpdatedBy() { return updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public void updateValue(String value, Long actorId, LocalDateTime when) {
        this.settingValue = value;
        this.updatedBy = actorId;
        this.updatedAt = when;
    }
}
