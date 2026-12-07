package com.hawkins.gallery.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class AiSettingsFileServiceTest {
    @TempDir
    Path tempDir;

    @Test
    void savesSettingsThatCanBeLoadedOnTheNextStartup() throws Exception {
        var service = new AiSettingsFileService(environment(tempDir));
        Properties settings = new Properties();
        settings.setProperty("spring.ai.ollama.chat.model", "qwen4:latest");
        settings.setProperty("app.ai.vision.enabled", "false");

        service.save(settings);

        assertThat(service.load()).containsAllEntriesOf(settings);
        assertThat(Files.exists(tempDir.resolve("gallery/ai-settings.properties"))).isTrue();
    }

    @Test
    void loadsEmptySettingsWhenNoOverridesHaveBeenSaved() throws Exception {
        var service = new AiSettingsFileService(environment(tempDir.resolve("missing")));

        assertThat(service.load()).isEmpty();
    }

    private MockEnvironment environment(Path dataRoot) {
        return new MockEnvironment().withProperty("GALLERY_DATA_ROOT", dataRoot.toString());
    }
}
