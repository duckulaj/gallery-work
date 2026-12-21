package com.hawkins.gallery.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentMap;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hawkins.gallery.repository.AssetEmbeddingRepository;
import com.hawkins.gallery.repository.AssetMetadataRepository;
import com.hawkins.gallery.repository.AssetRepository;

class AiEnrichmentCancellationTest {

    @Test
    @SuppressWarnings("unchecked")
    void cancellingInFlightWorkInterruptsItsWorkerThread() throws Exception {
        var executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>());
        var service = new AiEnrichmentService(
                mock(AssetRepository.class),
                mock(AssetMetadataRepository.class),
                mock(AssetEmbeddingRepository.class),
                mock(ImageService.class),
                mock(AiTaggingService.class),
                mock(EmbeddingService.class),
                mock(KnownFaceService.class),
                mock(FaceDetectionService.class),
                mock(PlatformTransactionManager.class),
                executor,
                new ObjectMapper(),
                mock(org.springframework.beans.factory.ObjectProvider.class));
        var inFlight = (ConcurrentMap<String, Future<?>>) ReflectionTestUtils.getField(service, "inFlight");
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        FutureTask<Void> task = new FutureTask<>(() -> {
            started.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException ex) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return null;
        });
        inFlight.put("asset-1", task);
        executor.execute(task);

        try {
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(service.cancelAllInFlight()).isEqualTo(1);
            assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }
}
