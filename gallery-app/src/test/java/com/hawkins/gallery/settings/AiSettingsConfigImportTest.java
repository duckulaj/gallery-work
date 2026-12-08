package com.hawkins.gallery.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Configuration;

class AiSettingsConfigImportTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsSavedAiSettingsAsConfigurationOnRestart() throws Exception {
        Path settingsDir = tempDir.resolve("gallery");
        Files.createDirectories(settingsDir);
        Files.writeString(settingsDir.resolve("ai-settings.properties"),
                "spring.ai.ollama.chat.model=qwen3.8:latest\n"
                        + "app.ai.vision.model=minicpm-v4.6:latest\n");

        String oldDataRoot = System.getProperty("GALLERY_DATA_ROOT");
        System.setProperty("GALLERY_DATA_ROOT", tempDir.toString());
        try (var context = new SpringApplicationBuilder(ProbeConfiguration.class)
                .web(WebApplicationType.NONE)
                .run()) {
            assertThat(context.getEnvironment().getProperty("spring.ai.ollama.chat.model"))
                    .isEqualTo("qwen3.8:latest");
            assertThat(context.getEnvironment().getProperty("app.ai.vision.model"))
                    .isEqualTo("minicpm-v4.6:latest");
        } finally {
            if (oldDataRoot == null) {
                System.clearProperty("GALLERY_DATA_ROOT");
            } else {
                System.setProperty("GALLERY_DATA_ROOT", oldDataRoot);
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ProbeConfiguration {
    }
}
