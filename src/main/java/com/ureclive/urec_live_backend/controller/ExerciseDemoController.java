package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.service.ExerciseDemoService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

/**
 * The pictures of the 3D exercise demos. Open to everyone, since image loaders don't send the sign-in
 * header. File names carry a hash of the content, so a picture can be cached for good.
 */
@RestController
@RequestMapping("/api/exercise-demos")
public class ExerciseDemoController {

    private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

    private final ExerciseDemoService demos;

    public ExerciseDemoController(ExerciseDemoService demos) {
        this.demos = demos;
    }

    @GetMapping("/{key}/{file}")
    public ResponseEntity<byte[]> get(@PathVariable String key, @PathVariable String file) {
        byte[] picture = demos.read(key, file)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok()
                .contentType(WEBP)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(picture);
    }
}
