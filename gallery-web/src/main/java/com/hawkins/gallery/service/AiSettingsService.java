package com.hawkins.gallery.service;

import com.hawkins.gallery.domain.AiSettings;
import com.hawkins.gallery.persistence.AiSettingsRepository;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.Properties;
import org.springframework.stereotype.Service;

@Service
public class AiSettingsService {
    private static final String SETTINGS_ID = "single-ai-settings";

    private final AiSettingsRepository aiSettingsRepository;

    public AiSettingsService(AiSettingsRepository aiSettingsRepository) {
        this.aiSettingsRepository = aiSettingsRepository;
    }

    public Properties loadSettings() {
        return aiSettingsRepository.findById(SETTINGS_ID)
                .map(AiSettings::getSettingsProperties)
                .map(AiSettingsService::decode)
                .orElseGet(Properties::new);
    }

    public void saveSettings(Properties properties) {
        StringWriter writer = new StringWriter();
        try {
            properties.store(writer, null);
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not encode AI settings", ex);
        }
        aiSettingsRepository.save(new AiSettings(SETTINGS_ID, writer.toString()));
    }

    private static Properties decode(String serialized) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(serialized));
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not decode stored AI settings", ex);
        }
        return properties;
    }
}
