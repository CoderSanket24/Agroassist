package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.service.SpeechService;
import com.codersanket.agroassist.service.SpeechService.PlaybackRequest;
import com.codersanket.agroassist.service.SpeechService.Transcript;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/speech")
public class SpeechController {
    private final SpeechService service;

    public SpeechController(SpeechService service) {
        this.service = service;
    }

    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Transcript> transcribe(
            @RequestParam("audio") MultipartFile audio,
            @RequestParam("language") @Pattern(regexp = "en|hi|mr") String language) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.transcribe(audio, language));
    }

    @PostMapping(value = "/synthesize", produces = "audio/wav")
    public ResponseEntity<byte[]> synthesize(@Valid @RequestBody PlaybackRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.synthesize(request));
    }
}
