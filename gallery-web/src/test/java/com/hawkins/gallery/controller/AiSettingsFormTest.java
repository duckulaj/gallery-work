package com.hawkins.gallery.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AiSettingsFormTest {
    @Test
    void settingsFormRoundTripsThroughOllamaProperties() {
        AiSettingsForm settings = new AiSettingsForm(
                "qwen4:latest", 0.2, "mxbai-embed-large:latest",
                true, 6, 4000, 6,
                true, "minicpm-v4.6:latest", 0.0, 512, 768, 4096, 40, 0.9, 1.1, 512, "10m",
                true, 0.4, 250, 16, 4,
                true, 0.2, 250, 16, 4);

        AiSettingsForm loaded = AiSettingsForm.from(new MockEnvironment(), settings.toProperties());

        assertThat(loaded).isEqualTo(settings);
    }

    @Test
    void usesApplicationDefaultsWhenNoSavedSettingsExist() {
        AiSettingsForm settings = AiSettingsForm.from(new MockEnvironment(), new Properties());

        assertThat(settings.chatModel()).isEqualTo("qwen4:latest");
        assertThat(settings.embeddingModel()).isEqualTo("mxbai-embed-large:latest");
        assertThat(settings.visionModel()).isEqualTo("minicpm-v4.6:latest");
        assertThat(settings.nsfwReviewThreshold()).isEqualTo(0.2);
    }
}
