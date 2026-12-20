package com.hawkins.gallery.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hawkins.gallery.domain.AiSettings;
import com.hawkins.gallery.persistence.AiSettingsRepository;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AiSettingsServiceTest {
    private static final String SETTINGS_ID = "single-ai-settings";

    @Mock
    AiSettingsRepository aiSettingsRepository;

    @InjectMocks
    AiSettingsService aiSettingsService;

    @Test
    void savesSettingsInTheRepositoryAndLoadsThemAgain() {
        Properties settings = new Properties();
        settings.setProperty("spring.ai.ollama.chat.model", "gemma3:4b");
        settings.setProperty("app.ai.vision.enabled", "false");

        aiSettingsService.saveSettings(settings);
        ArgumentCaptor<AiSettings> savedSettings = ArgumentCaptor.forClass(AiSettings.class);
        verify(aiSettingsRepository).save(savedSettings.capture());
        assertThat(savedSettings.getValue().getId()).isEqualTo(SETTINGS_ID);

        when(aiSettingsRepository.findById(eq(SETTINGS_ID))).thenReturn(Optional.of(savedSettings.getValue()));
        assertThat(aiSettingsService.loadSettings()).containsAllEntriesOf(settings);
    }

    @Test
    void loadsEmptySettingsWhenNoOverridesHaveBeenSaved() {
        when(aiSettingsRepository.findById(SETTINGS_ID)).thenReturn(Optional.empty());
        assertThat(aiSettingsService.loadSettings()).isEmpty();
    }
}
