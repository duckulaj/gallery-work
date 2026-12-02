package com.hawkins.gallery.observability;

import org.jspecify.annotations.NullMarked;

import com.hawkins.gallery.service.AiEnrichmentService;
import com.hawkins.gallery.service.FaceRecognitionQueueService;
import com.hawkins.gallery.review.service.NsfwJobProcessor;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

@Configuration(proxyBeanMethods = false)
@NullMarked
public class AiQueueMetrics {
    @Bean
    MeterBinder aiQueues(AiEnrichmentService enrichment, FaceRecognitionQueueService faces,
            NsfwJobProcessor nsfw) {
        return registry -> {
            queue(registry, "enrichment", enrichment,
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getInFlightCount(),
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getQueuedTaskCount());
            queue(registry, "face", faces,
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getInFlightCount(),
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getQueuedTaskCount());
            queue(registry, "nsfw", nsfw,
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getInFlightCount(),
                    service -> Objects.requireNonNull(service, "Gauge state must not be null").getQueuedTaskCount());
        };
    }

    private static <T> void queue(MeterRegistry registry, String name, T service,
            ToDoubleFunction<T> inFlight, ToDoubleFunction<T> queued) {
        Gauge.builder("gallery.ai.inflight", service, inFlight).tag("queue", name)
                .description("Submitted AI tasks, including executor waiting tasks").register(registry);
        Gauge.builder("gallery.ai.queued", service, queued).tag("queue", name)
                .description("AI tasks waiting in the local executor; excludes database backlog")
                .register(registry);
    }
}
