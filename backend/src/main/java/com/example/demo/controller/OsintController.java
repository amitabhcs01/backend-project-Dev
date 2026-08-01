package com.example.demo.controller;

import com.example.demo.dto.EvaluateRequest;
import com.example.demo.dto.EvaluateResponse;
import com.example.demo.dto.ProfileDiscoveryResponse;
import com.example.demo.service.OsintService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/osint")
@CrossOrigin(origins = "*")
public class OsintController {

    private static final Pattern EMAIL_REGEX = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,7}$");
    private final OsintService osintService;

    public OsintController(OsintService osintService) {
        this.osintService = osintService;
    }

    @GetMapping("/discover")
    public ResponseEntity<?> discover(
            @RequestParam("email") String email,
            @RequestParam(value = "simulateFailure", required = false) String simulateFailure) {
        
        if (email == null || email.trim().isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Email parameter is required."));
        }

        String cleanedEmail = email.trim();
        if (!EMAIL_REGEX.matcher(cleanedEmail).matches()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Invalid email address format."));
        }

        try {
            ProfileDiscoveryResponse response = osintService.discover(cleanedEmail, simulateFailure);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "An unexpected error occurred: " + e.getMessage()));
        }
    }

    @GetMapping("/discover/stream")
    public SseEmitter discoverStream(
            @RequestParam("email") String email,
            @RequestParam(value = "simulateFailure", required = false) String simulateFailure) {
        
        // Timeout after 15 seconds
        SseEmitter emitter = new SseEmitter(15000L);
        
        if (email == null || email.trim().isEmpty() || !EMAIL_REGEX.matcher(email.trim()).matches()) {
            try {
                emitter.send(SseEmitter.event().name("error").data("Invalid email address."));
                emitter.complete();
            } catch (Exception e) {
                // ignore
            }
            return emitter;
        }

        osintService.discoverStream(email.trim().toLowerCase(), simulateFailure, emitter);
        return emitter;
    }

    @PostMapping("/evaluate")
    public ResponseEntity<?> evaluate(@RequestBody EvaluateRequest request) {
        if (request.email() == null || request.email().trim().isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Email parameter is required."));
        }

        String cleanedEmail = request.email().trim();
        if (!EMAIL_REGEX.matcher(cleanedEmail).matches()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Invalid email address format."));
        }

        if (request.jobCriteria() == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Job criteria are required."));
        }

        try {
            EvaluateResponse response = osintService.evaluate(request);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "An unexpected error occurred: " + e.getMessage()));
        }
    }
}
