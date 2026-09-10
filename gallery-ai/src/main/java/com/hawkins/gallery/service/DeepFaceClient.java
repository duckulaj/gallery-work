package com.hawkins.gallery.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * HTTP client for the DeepFace ArcFace microservice (Python/FastAPI, port 8082).
 *
 * <p>Calls {@code POST /detect} with a multipart image and returns a list of
 * detected faces, each carrying a 512-D ArcFace embedding and a base-64 JPEG crop.
 *
 * <p>All failures are caught and logged; callers always receive an empty list on error
 * so face detection never blocks the main enrichment pipeline.
 */
@Slf4j
@RequiredArgsConstructor
public class DeepFaceClient {

    public record DetectedFace(
            BoundingBox bbox,
            float confidence,
            float[] embedding,
            byte[] cropJpeg
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BoundingBox(int x, int y, int w, int h) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record DetectionResponse(List<FaceResponse> faces) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record FaceResponse(
            BoundingBox bbox,
            Float confidence,
            float[] embedding,
            @JsonProperty("crop_b64") String cropBase64
    ) {
        private FaceResponse {
            Objects.requireNonNull(confidence, "Missing face confidence");
            Objects.requireNonNull(embedding, "Missing face embedding");
        }
    }

    private final RestClient restClient;
    private final ObjectMapper mapper;

    /** Detect all faces in {@code imagePath}. Returns an empty list if the service is
     *  unavailable or the image contains no detectable faces. */
    public List<DetectedFace> detect(Path imagePath) {
        long started = System.nanoTime();
        long requestFinished = 0;
        int faceCount = 0;
        String outcome = "error";
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new FileSystemResource(imagePath));

            String json = restClient.post()
                    .uri("/detect")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            requestFinished = System.nanoTime();
            List<DetectedFace> faces = parseFaces(json);
            faceCount = faces.size();
            outcome = "success";
            return faces;

        } catch (ResourceAccessException ex) {
            outcome = "unavailable";
            log.warn("DeepFace service unavailable ({}): face detection skipped for {}",
                    ex.getMessage(), imagePath.getFileName());
            return List.of();
        } catch (Exception ex) {
            log.error("DeepFace detect error for {}: {}", imagePath.getFileName(), ex.getMessage());
            return List.of();
        } finally {
            long finished = System.nanoTime();
            // Request includes upload, remote inference, and reading the response body.
            // Parsing includes JSON binding, embedding conversion, and crop decoding.
            log.debug("DeepFace timing: file={} outcome={} faces={} request_ms={} parse_ms={} total_ms={}",
                    imagePath.getFileName(), outcome, faceCount,
                    ((requestFinished == 0 ? finished : requestFinished) - started) / 1_000_000.0,
                    requestFinished == 0 ? null : (finished - requestFinished) / 1_000_000.0,
                    (finished - started) / 1_000_000.0);
        }
    }

    private List<DetectedFace> parseFaces(String json) throws Exception {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        DetectionResponse response = mapper.readValue(json, DetectionResponse.class);
        if (response == null || response.faces() == null || response.faces().isEmpty()) {
            return List.of();
        }

        return response.faces().stream().map(face -> {
            String b64 = face.cropBase64();
            byte[] crop = (b64 != null && !b64.isEmpty())
                    ? java.util.Base64.getDecoder().decode(b64)
                    : new byte[0];
            return new DetectedFace(face.bbox(), face.confidence(), face.embedding(), crop);
        }).toList();
    }
}
