package com.hawkins.gallery.controller;

import java.util.Properties;

import org.springframework.core.env.Environment;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record AiSettingsForm(
        @NotBlank String chatModel,
        @DecimalMin("0.0") @DecimalMax("2.0") double chatTemperature,
        @NotBlank String embeddingModel,
        boolean backgroundEnabled,
        @Min(1) int backgroundMaxInFlight,
        @Min(100) int backgroundFixedDelayMs,
        @Min(1) int backgroundWorkerThreads,
        boolean visionEnabled,
        @NotBlank String visionModel,
        @DecimalMin("0.0") @DecimalMax("2.0") double visionTemperature,
        @Min(1) int visionNumPredict,
        @Min(1) int visionResizeSize,
        @Min(1) int visionNumCtx,
        @Min(1) int visionTopK,
        @DecimalMin("0.0") @DecimalMax("1.0") double visionTopP,
        @DecimalMin("0.0") double visionRepeatPenalty,
        @Min(1) int visionNumBatch,
        @NotBlank String visionKeepAlive,
        boolean faceRecognitionEnabled,
        @DecimalMin("0.0") @DecimalMax("1.0") double faceRecognitionThreshold,
        @Min(100) int faceRecognitionFixedDelayMs,
        @Min(1) int faceRecognitionBatchSize,
        @Min(1) int faceRecognitionWorkerThreads,
        boolean nsfwEnabled,
        @DecimalMin("0.0") @DecimalMax("1.0") double nsfwReviewThreshold,
        @Min(100) int nsfwFixedDelayMs,
        @Min(1) int nsfwBatchSize,
        @Min(1) int nsfwWorkerThreads) {

    private static final String CHAT_MODEL = "spring.ai.ollama.chat.model";
    private static final String CHAT_TEMPERATURE = "spring.ai.ollama.chat.temperature";
    private static final String EMBEDDING_MODEL = "spring.ai.ollama.embedding.model";
    private static final String BACKGROUND = "app.ai.background.";
    private static final String VISION = "app.ai.vision.";
    private static final String FACE = "app.ai.face-recognition.";
    private static final String NSFW = "app.ai.nsfw.";

    static AiSettingsForm from(Environment environment, Properties saved) {
        return new AiSettingsForm(
                string(environment, saved, CHAT_MODEL, "qwen4:latest"),
                decimal(environment, saved, CHAT_TEMPERATURE, 0.2),
                string(environment, saved, EMBEDDING_MODEL, "mxbai-embed-large:latest"),
                bool(environment, saved, BACKGROUND + "enabled", true),
                integer(environment, saved, BACKGROUND + "max-in-flight", 6),
                integer(environment, saved, BACKGROUND + "fixed-delay-ms", 4000),
                integer(environment, saved, BACKGROUND + "worker-threads", 6),
                bool(environment, saved, VISION + "enabled", true),
                string(environment, saved, VISION + "model", "minicpm-v4.6:latest"),
                decimal(environment, saved, VISION + "temperature", 0.0),
                integer(environment, saved, VISION + "num-predict", 512),
                integer(environment, saved, VISION + "resize-size", 768),
                integer(environment, saved, VISION + "num-ctx", 4096),
                integer(environment, saved, VISION + "top-k", 40),
                decimal(environment, saved, VISION + "top-p", 0.9),
                decimal(environment, saved, VISION + "repeat-penalty", 1.1),
                integer(environment, saved, VISION + "num-batch", 512),
                string(environment, saved, VISION + "keep-alive", "10m"),
                bool(environment, saved, FACE + "enabled", true),
                decimal(environment, saved, FACE + "threshold", 0.4),
                integer(environment, saved, FACE + "fixed-delay-ms", 250),
                integer(environment, saved, FACE + "batch-size", 16),
                integer(environment, saved, FACE + "worker-threads", 4),
                bool(environment, saved, NSFW + "enabled", true),
                decimal(environment, saved, NSFW + "review-threshold", 0.2),
                integer(environment, saved, NSFW + "fixed-delay-ms", 250),
                integer(environment, saved, NSFW + "batch-size", 16),
                integer(environment, saved, NSFW + "worker-threads", 4));
    }

    Properties toProperties() {
        Properties properties = new Properties();
        put(properties, CHAT_MODEL, chatModel);
        put(properties, CHAT_TEMPERATURE, chatTemperature);
        put(properties, EMBEDDING_MODEL, embeddingModel);
        put(properties, BACKGROUND + "enabled", backgroundEnabled);
        put(properties, BACKGROUND + "max-in-flight", backgroundMaxInFlight);
        put(properties, BACKGROUND + "fixed-delay-ms", backgroundFixedDelayMs);
        put(properties, BACKGROUND + "worker-threads", backgroundWorkerThreads);
        put(properties, VISION + "enabled", visionEnabled);
        put(properties, VISION + "model", visionModel);
        put(properties, VISION + "temperature", visionTemperature);
        put(properties, VISION + "num-predict", visionNumPredict);
        put(properties, VISION + "resize-size", visionResizeSize);
        put(properties, VISION + "num-ctx", visionNumCtx);
        put(properties, VISION + "top-k", visionTopK);
        put(properties, VISION + "top-p", visionTopP);
        put(properties, VISION + "repeat-penalty", visionRepeatPenalty);
        put(properties, VISION + "num-batch", visionNumBatch);
        put(properties, VISION + "keep-alive", visionKeepAlive);
        put(properties, FACE + "enabled", faceRecognitionEnabled);
        put(properties, FACE + "threshold", faceRecognitionThreshold);
        put(properties, FACE + "fixed-delay-ms", faceRecognitionFixedDelayMs);
        put(properties, FACE + "batch-size", faceRecognitionBatchSize);
        put(properties, FACE + "worker-threads", faceRecognitionWorkerThreads);
        put(properties, NSFW + "enabled", nsfwEnabled);
        put(properties, NSFW + "review-threshold", nsfwReviewThreshold);
        put(properties, NSFW + "fixed-delay-ms", nsfwFixedDelayMs);
        put(properties, NSFW + "batch-size", nsfwBatchSize);
        put(properties, NSFW + "worker-threads", nsfwWorkerThreads);
        return properties;
    }

    private static String string(Environment environment, Properties saved, String key, String fallback) {
        return saved.getProperty(key, environment.getProperty(key, fallback));
    }

    private static boolean bool(Environment environment, Properties saved, String key, boolean fallback) {
        return Boolean.parseBoolean(string(environment, saved, key, Boolean.toString(fallback)));
    }

    private static int integer(Environment environment, Properties saved, String key, int fallback) {
        return Integer.parseInt(string(environment, saved, key, Integer.toString(fallback)));
    }

    private static double decimal(Environment environment, Properties saved, String key, double fallback) {
        return Double.parseDouble(string(environment, saved, key, Double.toString(fallback)));
    }

    private static void put(Properties properties, String key, Object value) {
        properties.setProperty(key, value.toString());
    }
}
