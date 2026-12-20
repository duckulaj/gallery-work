package com.hawkins.gallery.config;

import java.io.IOException;
import java.io.StringReader;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;

public class AiSettingsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    private static final String SETTINGS_ID = "single-ai-settings";
    private static final String LOAD_SETTINGS_SQL =
            "select settings_properties from ai_settings where id = ?";

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String url = environment.getProperty("spring.datasource.url");
        if (url == null || url.isBlank()) {
            return;
        }

        String username = environment.getProperty("spring.datasource.username");
        String password = environment.getProperty("spring.datasource.password");
        try (Connection connection = DriverManager.getConnection(url, username, password);
                PreparedStatement statement = connection.prepareStatement(LOAD_SETTINGS_SQL)) {
            statement.setString(1, SETTINGS_ID);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    environment.getPropertySources().addAfter(
                            "systemEnvironment",
                            new PropertiesPropertySource("databaseAiSettings", decode(result.getString(1))));
                }
            }
        } catch (SQLException ex) {
            if (!"42P01".equals(ex.getSQLState())) {
                throw new IllegalStateException("Could not load AI settings from the configured database", ex);
            }
        }
    }

    private static Properties decode(String serialized) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(serialized));
        } catch (IOException ex) {
            throw new IllegalStateException("Could not decode AI settings from the configured database", ex);
        }
        return properties;
    }
}
