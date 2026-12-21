package com.hawkins.gallery.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import org.springframework.ai.chat.client.ChatClient;

class LoggingServiceTest {

    @TempDir
    Path tempDirectory;

    @Test
    void logViewReturnsOnlyTheMostRecentLines() throws Exception {
        Path logFile = tempDirectory.resolve("gallery.log");
        Files.write(logFile, IntStream.range(0, 550).mapToObj(index -> "line-" + index).toList());
        LoggingService service = new LoggingService(mock(ChatClient.class), tempDirectory.toString());

        LoggingService.LogView result = service.logView();

        assertThat(result.error()).isNull();
        assertThat(result.lines()).hasSize(500);
        assertThat(result.lines().getFirst()).isEqualTo("line-50");
        assertThat(result.lines().getLast()).isEqualTo("line-549");
        service.destroy();
    }

    @Test
    void logViewExposesMissingLogFileAsAnError() {
        LoggingService service = new LoggingService(mock(ChatClient.class), tempDirectory.toString());

        LoggingService.LogView result = service.logView();

        assertThat(result.lines()).isEmpty();
        assertThat(result.error()).contains("Unable to read application log");
        service.destroy();
    }

    @Test
    void capturesLoggedExceptionDetails() {
        LoggingService service = new LoggingService(mock(ChatClient.class), tempDirectory.toString());
        service.afterSingletonsInstantiated();
        try {
            LoggerFactory.getLogger(LoggingServiceTest.class)
                    .error("Unable to process test item", new IllegalStateException("diagnostic-marker"));

            assertThat(service.recentExceptions()).hasSize(1);
            assertThat(service.recentExceptions().getFirst().summary()).isEqualTo("Unable to process test item");
            assertThat(service.recentExceptions().getFirst().details()).contains("diagnostic-marker");
        } finally {
            service.destroy();
        }
    }
}
