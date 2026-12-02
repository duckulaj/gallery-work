package com.hawkins.gallery.service;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class AiSettingsFileService {
    private final Path settingsFile;

    public AiSettingsFileService(Environment environment) {
        String configuredRoot = environment.getProperty("GALLERY_DATA_ROOT");
        Path root;
        if (configuredRoot == null || configuredRoot.isBlank()) {
            root = Path.of(environment.getRequiredProperty("user.home")).resolve("Gallery-App").resolve("data");
        } else {
            root = Path.of(configuredRoot);
        }
        this.settingsFile = root.resolve("gallery").resolve("ai-settings.properties").toAbsolutePath().normalize();
    }

    public Properties load() throws IOException {
        Properties properties = new Properties();
        if (Files.exists(settingsFile)) {
            try (Reader reader = Files.newBufferedReader(settingsFile)) {
                properties.load(reader);
            }
        }
        return properties;
    }

    public void save(Properties properties) throws IOException {
        Path parent = settingsFile.getParent();
        Files.createDirectories(parent);
        Path temporaryFile = Files.createTempFile(parent, "ai-settings-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporaryFile)) {
                properties.store(writer, "Gallery AI settings");
            }
            try {
                Files.move(temporaryFile, settingsFile, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporaryFile, settingsFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }
}
