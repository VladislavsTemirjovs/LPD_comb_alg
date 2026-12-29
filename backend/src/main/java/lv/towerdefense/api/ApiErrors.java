package lv.towerdefense.api;

import lv.towerdefense.scenario.InvalidScenarioException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** Error bodies of the REST API: {@code {"error": "...", "details": [...]}}. */
@RestControllerAdvice
public class ApiErrors {

    @ExceptionHandler(InvalidScenarioException.class)
    public ResponseEntity<Map<String, Object>> invalidScenario(InvalidScenarioException e) {
        return ResponseEntity.badRequest().body(Map.of("error", "invalid scenario", "details", e.getErrors()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage()), "details", List.of()));
    }

    /** Score analysis without a valid Timefold Enterprise license: 503 with the explanation instead of a bare 500. */
    @ExceptionHandler(LicenseRequiredException.class)
    public ResponseEntity<Map<String, Object>> licenseRequired(LicenseRequiredException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", e.getMessage(), "details", List.of()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, Object>> notFound(NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", String.valueOf(e.getMessage()), "details", List.of()));
    }
}
