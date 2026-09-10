package com.hawkins.gallery.service;

import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class DeepFaceClientTest {
    @TempDir Path directory;

    @Test
    void decodesServiceResponseAndPreservesBoundingBoxJson() throws Exception {
        var faces = detect("""
                {"extra":"ignored","faces":[{
                  "bbox":{"x":1,"y":2,"w":30,"h":40},
                  "confidence":0.95,"embedding":[1,0.5,-0.25],
                  "crop_b64":"AQID","extra":"ignored"
                }]}
                """);
        assertEquals(1, faces.size());
        var face = faces.getFirst();
        assertEquals(new DeepFaceClient.BoundingBox(1, 2, 30, 40), face.bbox());
        assertEquals(0.95f, face.confidence());
        assertArrayEquals(new float[]{1, 0.5f, -0.25f}, face.embedding());
        assertArrayEquals(new byte[]{1, 2, 3}, face.cropJpeg());
        var mapper = new ObjectMapper();
        assertEquals(mapper.readTree("{\"x\":1,\"y\":2,\"w\":30,\"h\":40}"),
                mapper.valueToTree(face.bbox()));
    }

    @Test
    void allowsMissingCrop() throws Exception {
        var faces = detect("""
                {"faces":[{"confidence":1,"embedding":[0]}]}
                """);
        assertEquals(1, faces.size());
        assertArrayEquals(new byte[0], faces.getFirst().cropJpeg());
    }

    @Test
    void treatsEmptyOrInvalidResponsesAsNoDetections() throws Exception {
        for (String json : new String[]{"", "{}", "{\"faces\":[]}", "not json",
                "{\"faces\":[{\"embedding\":[1]}]}",
                "{\"faces\":[{\"confidence\":1}]}",
                "{\"faces\":[{\"confidence\":1,\"embedding\":[1],\"crop_b64\":\"!\"}]}"}) {
            assertTrue(detect(json).isEmpty(), json);
        }
    }

    private java.util.List<DeepFaceClient.DetectedFace> detect(String json) throws Exception {
        Path image = directory.resolve("image.jpg");
        Files.write(image, new byte[]{1, 2, 3});
        var builder = RestClient.builder().baseUrl("http://faces");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://faces/detect"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        var result = new DeepFaceClient(builder.build(), new ObjectMapper()).detect(image);
        server.verify();
        return result;
    }
}
