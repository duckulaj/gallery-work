package com.hawkins.gallery.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Column;
import jakarta.persistence.Table;

@Entity
@Table(name = "ai_settings")
public class AiSettings {
    @Id
    @Column(length = 64)
    private String id; // Use a fixed ID for single settings record

    @Column(name = "settings_properties", nullable = false, columnDefinition = "text")
    private String settingsProperties;

    protected AiSettings() {
    }

    public AiSettings(String id, String settingsProperties) {
        this.id = id;
        this.settingsProperties = settingsProperties;
    }

    public String getId() {
        return id;
    }

    public String getSettingsProperties() {
        return settingsProperties;
    }
}