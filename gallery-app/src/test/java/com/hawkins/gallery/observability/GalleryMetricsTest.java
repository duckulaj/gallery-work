package com.hawkins.gallery.observability;

import com.hawkins.gallery.service.AssetService;
import com.hawkins.gallery.service.AiEnrichmentService;
import com.hawkins.gallery.service.FaceRecognitionQueueService;
import com.hawkins.gallery.review.service.NsfwJobProcessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GalleryMetricsTest {
    @Test
    void proxyRecordsPartialIndexAndPropagatesFailures() {
        var registry = new SimpleMeterRegistry();
        var target = mock(AssetService.class);
        when(target.indexDirectory("folder", "/images", true)).thenReturn(
                new AssetService.DirectoryIndexResult("/images", 3, 2, 1, true, "album"));
        when(target.indexDirectory("folder", "/missing", true))
                .thenThrow(new IllegalStateException("missing"));
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new GalleryMetrics(registry));
        AssetService proxy = factory.getProxy();
        assertThat(proxy.indexDirectory("folder", "/images", true).indexed()).isEqualTo(3);
        assertThat(registry.get("gallery.indexing.assets").tag("outcome", "indexed").counter().count()).isEqualTo(3);
        assertThat(registry.get("gallery.indexing.duration").tag("outcome", "partial").timer().count()).isEqualTo(1);
        assertThatThrownBy(() -> proxy.indexDirectory("folder", "/missing", true))
                .isInstanceOf(IllegalStateException.class).hasMessage("missing");
        assertThat(registry.get("gallery.indexing.duration").tag("outcome", "error").timer().count()).isEqualTo(1);
    }

    @Test
    void queueGaugesReadLiveCounts() {
        var enrichment = mock(AiEnrichmentService.class);
        var faces = mock(FaceRecognitionQueueService.class);
        var nsfw = mock(NsfwJobProcessor.class);
        var registry = new SimpleMeterRegistry();
        new AiQueueMetrics().aiQueues(enrichment, faces, nsfw).bindTo(registry);
        when(enrichment.getInFlightCount()).thenReturn(6);
        when(enrichment.getQueuedTaskCount()).thenReturn(2);
        assertThat(registry.get("gallery.ai.inflight").tag("queue", "enrichment").gauge().value()).isEqualTo(6);
        assertThat(registry.get("gallery.ai.queued").tag("queue", "enrichment").gauge().value()).isEqualTo(2);
        when(enrichment.getInFlightCount()).thenReturn(0);
        assertThat(registry.get("gallery.ai.inflight").tag("queue", "enrichment").gauge().value()).isZero();
        assertThat(registry.get("gallery.ai.inflight").tag("queue", "face").gauge().value()).isZero();
        assertThat(registry.get("gallery.ai.inflight").tag("queue", "nsfw").gauge().value()).isZero();
    }
}
