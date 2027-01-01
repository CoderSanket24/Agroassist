package com.codersanket.agroassist.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SpeechService {
    public record Transcript(String text, String language) {}
    public record PlaybackRequest(
            @NotBlank @Pattern(regexp = "en|hi|mr") String language,
            @NotBlank @Size(max = 2000) String text) {}

    private final RestClient client;

    public SpeechService(RestClient.Builder builder, @Value("${services.yolo.base-url}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(4));
        factory.setReadTimeout(Duration.ofSeconds(90));
        client = builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public Transcript transcribe(MultipartFile audio, String language) {
        if (audio.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty recording");
        }
        if (audio.getSize() > 2 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.valueOf(413), "Recording too large");
        }
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("language", language);
        try {
            parts.add("audio", new ByteArrayResource(audio.getBytes()) {
                @Override public String getFilename() { return "question.audio"; }
            });
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot read recording");
        }
        var result = call(() -> client.post().uri("/speech/transcribe").body(parts).retrieve().body(Transcript.class));
        if (result == null || !language.equals(result.language()) || result.text() == null
                || result.text().isBlank() || result.text().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid transcript");
        }
        return result;
    }

    public byte[] synthesize(PlaybackRequest request) {
        byte[] wav = call(() -> client.post().uri("/speech/synthesize").body(request).retrieve().body(byte[].class));
        if (wav == null || wav.length <= 44 || wav.length > 8 * 1024 * 1024 + 44
                || wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F'
                || wav[8] != 'W' || wav[9] != 'A' || wav[10] != 'V' || wav[11] != 'E') {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid audio response");
        }
        return wav;
    }

    private <T> T call(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RestClientResponseException e) {
            switch (e.getStatusCode().value()) {
                case 413, 415, 422 -> throw new ResponseStatusException(e.getStatusCode(), "Please check your input");
                default -> throw unavailable();
            }
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local speech service unavailable");
    }
}
