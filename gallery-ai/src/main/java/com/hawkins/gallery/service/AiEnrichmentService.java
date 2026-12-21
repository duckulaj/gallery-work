package com.hawkins.gallery.service;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.annotation.PostConstruct;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hawkins.gallery.domain.AiStatus;
import com.hawkins.gallery.domain.Asset;
import com.hawkins.gallery.domain.AssetMetadata;
import com.hawkins.gallery.repository.AssetEmbeddingRepository;
import com.hawkins.gallery.repository.AssetMetadataRepository;
import com.hawkins.gallery.repository.AssetRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiEnrichmentService {
    /** Submitted work, including tasks waiting for a worker; excludes database backlog. */
    public int getInFlightCount() {
        return inFlight.size();
    }

    public int getQueuedTaskCount() {
        return ((java.util.concurrent.ThreadPoolExecutor) enrichmentExecutor).getQueue().size();
    }

    private final AssetRepository assets;
    private final AssetMetadataRepository metas;
    private final AssetEmbeddingRepository embeddings;
    private final ImageService images;
    private final AiTaggingService ai;
    private final EmbeddingService embed;
    private final KnownFaceService knownFaces;
    private final FaceDetectionService faceDetection;
    private final PlatformTransactionManager transactionManager;
    private final ExecutorService enrichmentExecutor;
    private final ObjectMapper mapper;
    private final ObjectProvider<NsfwDetectionService> nsfwDetection;
    private final java.util.concurrent.ConcurrentMap<String, Future<?>> inFlight = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, ActiveProcessState> activeProcesses = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicBoolean knownFaceApplicationActive = new AtomicBoolean();
    private final AtomicInteger knownFaceMatches = new AtomicInteger();
    private final java.util.Set<String> knownFaceApplicationAssets = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ReentrantLock knownFaceLock = new ReentrantLock();
    private TransactionTemplate txTemplate;

    @Value("${app.ai.background.enabled:true}")
    private boolean enabled;

    @Value("${app.ai.background.max-in-flight:${app.ai.background.batch-size:2}}")
    private int maxInFlight;

    /**
     * Guards the background scheduler. Starts {@code false} on every JVM start so
     * the scheduler is idle until the user (or the night scheduler) explicitly
     * queues work. This avoids a mass-UPDATE on the asset_metadata table at startup
     * which would create index bloat and stale planner statistics.
     */
    private volatile boolean queueActive = false;

    /** Called by controllers and the night scheduler when they queue work. */
    public void activateQueue() {
        queueActive = true;
    }

    /** Called by the halt endpoint and the night scheduler's end window. */
    public void deactivateQueue() {
        queueActive = false;
    }

    public void trackKnownFaceApplication(Collection<String> assetIds) {
        knownFaceLock.lock();
        try {
            knownFaceMatches.set(0);
            knownFaceApplicationAssets.clear();
            knownFaceApplicationAssets.addAll(assetIds);
            knownFaceApplicationActive.set(true);
            log.info("Apply known faces started for {} asset(s)", assetIds.size());
        } finally {
            knownFaceLock.unlock();
        }
    }

    @PostConstruct
    void resetInterruptedJobsOnStartup() {
        // Only reset rows that were mid-flight when the JVM was killed (PROCESSING → FAILED).
        // PENDING/RETRY rows are left intact; they will be processed once the queue
        // is explicitly activated (activateQueue). This avoids a mass-UPDATE that
        // would bloat the idx_asset_metadata_ai_queue index and cause expensive
        // post-restart scans.
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> {
            int failed = metas.resetInterruptedProcessing();
            if (failed > 0) {
                log.info("Startup: reset {} interrupted PROCESSING job(s) to FAILED", failed);
            }
        });
    }

    @Scheduled(fixedDelayString = "${app.ai.background.fixed-delay-ms:5000}")
    public void processQueue() {
        if (!enabled || !queueActive) {
            return;
        }

        int availableSlots = Math.max(1, maxInFlight) - inFlight.size();
        if (availableSlots <= 0) {
            return;
        }

        var ids = metas.findNextAiQueueIds(availableSlots);
        if (ids.isEmpty()) {
            knownFaceLock.lock();
            try {
                if (knownFaceApplicationActive.compareAndSet(true, false)) {
                    log.info("Apply known faces complete: {} face(s) matched", knownFaceMatches.get());
                    knownFaceApplicationAssets.clear();
                }
            } finally {
                knownFaceLock.unlock();
            }
            return;
        }

        for (String id : ids) {
            submitAsset(id);
        }
    }

    private void submitAsset(String assetId) {
        FutureTask<Void> task = new FutureTask<>(() -> {
            processAsset(assetId);
            return null;
        }) {
            @Override
            protected void done() {
                inFlight.remove(assetId, this);
            }
        };
        if (inFlight.putIfAbsent(assetId, task) == null) {
            try {
                enrichmentExecutor.execute(task);
            } catch (RuntimeException ex) {
                inFlight.remove(assetId, task);
                throw ex;
            }
        }
    }

    private void processAsset(String assetId) {
        try {
            Optional<EnrichmentIntermediate> result = claimAndAnalyse(assetId);
            if (result.isEmpty()) {
                return;
            }
            EnrichmentIntermediate intermediate = result.orElseThrow();
            checkForCancellation(assetId);

            if (intermediate.applyKnownFaces() && intermediate.faceResult() != null) {
                knownFaceMatches.addAndGet(intermediate.faceResult().matchedFaces());
            }

            updateActiveStage(assetId, "NSFW queue");
            long nsfwQueueStart = System.currentTimeMillis();
            queueNsfwIfNeeded(assetId);
            long nsfwQueueMs = System.currentTimeMillis() - nsfwQueueStart;
            checkForCancellation(assetId);

            updateActiveStage(assetId, "Embedding");
            long embedStart = System.currentTimeMillis();
            float[] vector = embed.embed(buildEmbeddingText(
                    intermediate.snapshot(), intermediate.aiAnalysis(), intermediate.original()));
            checkForCancellation(assetId);
            long embedMs = System.currentTimeMillis() - embedStart;
            updateActiveStage(assetId, "Persistence");
            persistAsset(intermediate, vector, embedMs, nsfwQueueMs);
        } catch (CancellationException ex) {
            log.info("AI enrichment for asset {} stopped", assetId);
        } catch (Exception ex) {
            log.error("Embedding failed for asset {}: {}", assetId, ex.getMessage());
            markFailed(assetId, ex);
        } finally {
            activeProcesses.remove(assetId);
        }
    }

    /**
     * Cancel all in-flight enrichment tasks. Attempts to cancel running futures.
     * Returns the number of tasks that were requested to cancel.
     */
    public int cancelAllInFlight() {
        String[] keys = inFlight.keySet().toArray(new String[0]);
        int cancelled = 0;
        for (String id : keys) {
            Future<?> task = inFlight.get(id);
            if (task != null && task.cancel(true)) {
                cancelled++;
            }
        }
        log.info("Requested cancellation of {} in-flight AI enrichment tasks", cancelled);
        return cancelled;
    }

    public AiQueueStats stats() {
        long pending = metas.countByAiStatus(AiStatus.PENDING) + metas.countByAiStatus(AiStatus.RETRY);
        long processing = metas.countByAiStatus(AiStatus.PROCESSING);
        long complete = metas.countByAiStatus(AiStatus.COMPLETE);
        long failed = metas.countByAiStatus(AiStatus.FAILED);
        long cancelled = metas.countByAiStatus(AiStatus.CANCELLED);
        return new AiQueueStats(pending, processing, complete, failed, cancelled);
    }

    public List<ActiveProcess> slowestActiveProcesses() {
        long now = System.currentTimeMillis();
        return activeProcesses.entrySet().stream()
                .map(entry -> {
                    ActiveProcessState state = entry.getValue();
                    return new ActiveProcess(entry.getKey(), state.filename(), state.stage(),
                            now - state.startedAtMs(), now - state.stageStartedAtMs());
                })
                .sorted((left, right) -> Long.compare(right.elapsedMs(), left.elapsedMs()))
                .toList();
    }

    /** Claim the asset and run EXIF, vision, and face matching. Empty means skipped or failed. */
    private Optional<EnrichmentIntermediate> claimAndAnalyse(String assetId) {
        if (!claim(assetId)) {
            return Optional.empty();
        }
        boolean applyKnownFaces = knownFaceApplicationAssets.remove(assetId);
        try {
            checkForCancellation(assetId);
            AssetSnapshot snapshot = loadSnapshot(assetId);
            Path original = Path.of(snapshot.storagePath()).toAbsolutePath().normalize();
            startActiveProcess(assetId, snapshot.filename(), "EXIF extraction");

            org.springframework.util.StopWatch sw =
                    new org.springframework.util.StopWatch("Enrichment for " + snapshot.filename());

            sw.start("EXIF extraction");
            Map<String, String> exif = images.exif(original);
            sw.stop();
            checkForCancellation(assetId);

            updateActiveStage(assetId, "AI tagging/vision");
            sw.start("AI tagging/vision");
            AiTaggingService.AiImageAnalysis aiAnalysis = ai.analyzeImage(original, snapshot.filename(), exif);
            sw.stop();
            checkForCancellation(assetId);

            updateActiveStage(assetId, "Face detection");
            sw.start("Face detection");
            FaceDetectionService.FaceDetectionSummary faceResult =
                    faceDetection.detectAndRecognise(assetId, original);
            sw.stop();
            checkForCancellation(assetId);

            return Optional.of(new EnrichmentIntermediate(
                    assetId, snapshot, original, exif, aiAnalysis, faceResult, applyKnownFaces, sw));
        } catch (CancellationException ex) {
            activeProcesses.remove(assetId);
            return Optional.empty();
        } catch (Exception ex) {
            if (Thread.currentThread().isInterrupted() || isMarkedCancelled(assetId)) {
                Thread.currentThread().interrupt();
                activeProcesses.remove(assetId);
                return Optional.empty();
            }
            markFailed(assetId, ex);
            activeProcesses.remove(assetId);
            return Optional.empty();
        }
    }

    private void checkForCancellation(String assetId) {
        if (Thread.currentThread().isInterrupted() || isMarkedCancelled(assetId)) {
            throw new CancellationException("AI enrichment cancelled");
        }
    }

    private boolean isMarkedCancelled(String assetId) {
        return metas.findById(assetId)
                .map(metadata -> metadata.getAiStatus() == AiStatus.CANCELLED)
                .orElse(false);
    }

    /** Persist pre-computed embedding and AI analysis to the DB. */
    private void persistAsset(EnrichmentIntermediate ir, float[] vector, long embedMs, long nsfwQueueMs) {
        try {
            if (Thread.currentThread().isInterrupted()) {
                throw new RuntimeException("Enrichment interrupted");
            }
            if (metas.findById(ir.assetId())
                    .filter(metadata -> metadata.getAiStatus() == AiStatus.CANCELLED)
                    .isPresent()) {
                log.info("Enrichment for asset {} aborted because metadata marked CANCELLED", ir.assetId());
                return;
            }

            long persistStart = System.currentTimeMillis();
            tx().executeWithoutResult(status -> {
                Asset asset = assets.findById(ir.assetId()).orElseThrow();
                AssetMetadata m = metas.findById(ir.assetId()).orElseGet(AssetMetadata::new);
                if (m.getAiStatus() == AiStatus.CANCELLED) {
                    log.info("Not marking asset {} COMPLETE because status is already CANCELLED", ir.assetId());
                    return;
                }
                m.setAsset(asset);
                m.setAiCaption(ir.aiAnalysis().caption());
                m.setAiTags(ir.aiAnalysis().tags());
                m.setDominantColors(ir.aiAnalysis().dominantColors());
                m.setFaceCount(ir.aiAnalysis().faceCount());
                // If DeepFace detected faces, its recognised names take precedence;
                // otherwise fall back to the vision model's face_names output.
                List<String> deepFaceNames = ir.faceResult() != null
                        ? ir.faceResult().recognisedNames() : List.of();
                if (ir.faceResult() != null && ir.faceResult().totalFaces() > 0) {
                    m.setFaceCount(ir.faceResult().totalFaces());
                }
                // Preserve manually tagged face names by merging existing DB names with AI-detected ones.
                // Without this, a full re-index would overwrite user-applied face tags.
                m.setFaceNames(knownFaces.mergeRecognisedNames(
                        m.getFaceNames(),
                        deepFaceNames.isEmpty()
                                ? knownFaces.readJsonList(ir.aiAnalysis().faceNames())
                                : deepFaceNames,
                        knownFaces.readJsonList(ir.aiAnalysis().faceDescriptions())));
                m.setFaceDescriptions(ir.aiAnalysis().faceDescriptions());
                m.setSceneType(ir.aiAnalysis().sceneType());
                m.setSceneLabels(ir.aiAnalysis().sceneLabels());
                m.setExifJson(toJson(ir.exif()));
                m.setAiModel(ir.aiAnalysis().model());
                m.setAiStatus(AiStatus.COMPLETE);
                m.setAiError(null);
                m.setAiUpdatedAt(Instant.now());
                for (org.springframework.util.StopWatch.TaskInfo info : ir.sw().getTaskInfo()) {
                    switch (info.getTaskName()) {
                        case "EXIF extraction" -> m.setTimingExifMs(info.getTimeMillis());
                        case "AI tagging/vision" -> m.setTimingAiMs(info.getTimeMillis());
                        case "Face detection" -> m.setTimingFaceMs(info.getTimeMillis());
                    }
                }
                m.setTimingEmbedMs(embedMs);
                m.setTimingTotalMs(ir.sw().getTotalTimeMillis() + embedMs);
                metas.save(m);

                String model = "ollama:mxbai-embed-large";
                String vectorJson = embed.toJson(vector);
                embeddings.upsertVector(
                        ir.assetId(), model, vector.length,
                        embed.toPgVectorLiteral(vector), vectorJson);
            });
            long persistMs = System.currentTimeMillis() - persistStart;
            log.info("{} | stages: {} | nsfw_queue: {}ms | embed: {}ms | persist: {}ms | total: {}ms",
                    ir.sw().shortSummary(), stageBreakdown(ir.sw()), nsfwQueueMs, embedMs, persistMs,
                    ir.sw().getTotalTimeMillis() + nsfwQueueMs + embedMs + persistMs);
        } catch (Exception ex) {
            markFailed(ir.assetId(), ex);
        } finally {
            activeProcesses.remove(ir.assetId());
        }
    }

    private void startActiveProcess(String assetId, String filename, String stage) {
        long now = System.currentTimeMillis();
        activeProcesses.put(assetId, new ActiveProcessState(filename, stage, now, now));
    }

    private void updateActiveStage(String assetId, String stage) {
        long now = System.currentTimeMillis();
        activeProcesses.computeIfPresent(assetId, (id, current) ->
                new ActiveProcessState(current.filename(), stage, current.startedAtMs(), now));
    }

    private void queueNsfwIfNeeded(String assetId) {
        NsfwDetectionService detector = nsfwDetection.getIfAvailable();
        if (detector == null) {
            return;
        }
        try {
            if (detector.hasResult(assetId)) {
                log.debug("NSFW detection already exists for asset {}; skipping enqueue", assetId);
                return;
            }
            detector.queueAsset(assetId);
        } catch (Exception ex) {
            log.warn("Could not enqueue NSFW detection for asset {}: {}", assetId, ex.getMessage());
        }
    }

    private String stageBreakdown(org.springframework.util.StopWatch sw) {
        return java.util.Arrays.stream(sw.getTaskInfo())
                .map(info -> info.getTaskName() + "=" + info.getTimeMillis() + "ms")
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private record EnrichmentIntermediate(
            String assetId,
            AssetSnapshot snapshot,
            Path original,
            Map<String, String> exif,
            AiTaggingService.AiImageAnalysis aiAnalysis,
            FaceDetectionService.FaceDetectionSummary faceResult,
            boolean applyKnownFaces,
            org.springframework.util.StopWatch sw) {}

    private boolean claim(String assetId) {
        Boolean claimed = tx().execute(status -> {
            return metas.claimForAi(assetId) == 1;
        });
        return Boolean.TRUE.equals(claimed);
    }

    private AssetSnapshot loadSnapshot(String assetId) {
        return tx().execute(status -> {
            Asset asset = assets.findById(assetId).orElseThrow();
            return new AssetSnapshot(asset.getId(), asset.getFilename(), asset.getStoragePath());
        });
    }

    private void markFailed(String assetId, Exception ex) {
        tx().executeWithoutResult(status -> metas.findById(assetId).ifPresent(m -> {
            // If the metadata has already been set to CANCELLED due to a user cancellation,
            // don't overwrite the cancellation message with the exception text.
            if (m.getAiStatus() == AiStatus.CANCELLED && "Cancelled by user".equals(m.getAiError())) {
                return;
            }
            m.setAiStatus(AiStatus.FAILED);
            m.setAiError(trim(ex.getMessage(), 1800));
            m.setAiUpdatedAt(Instant.now());
            metas.save(m);
        }));
    }

    private TransactionTemplate tx() {
        if (txTemplate == null) {
            txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }
        return txTemplate;
    }

    private String buildEmbeddingText(AssetSnapshot asset, AiTaggingService.AiImageAnalysis analysis, Path original) {
        return String.join("\n",
                safe(asset.filename()),
                safe(asset.storagePath()),
                original == null ? "" : safe(original.toAbsolutePath().normalize().toString()),
                safe(analysis.caption()),
                safe(analysis.tags()),
                safe(analysis.dominantColors()),
                safe(analysis.faceNames()),
                safe(analysis.faceDescriptions()),
                safe(analysis.sceneType()),
                safe(analysis.sceneLabels()));
    }

    private String toJson(Object values) {
        try {
            return mapper.writeValueAsString(values);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return "{}";
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String trim(String value, int max) {
        if (value == null) {
            return "Unknown AI enrichment failure";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record AssetSnapshot(String id, String filename, String storagePath) {
    }

    private record ActiveProcessState(String filename, String stage, long startedAtMs, long stageStartedAtMs) {
    }

    public record ActiveProcess(String assetId, String filename, String stage, long elapsedMs, long stageElapsedMs) {
    }

    public record AiQueueStats(long pending, long processing, long complete, long failed, long cancelled) {
        public String summary() {
            return "AI queue: " + pending + " pending, " + processing + " processing, " + complete + " complete, " + failed + " failed, " + cancelled + " cancelled.";
        }
    }
}
