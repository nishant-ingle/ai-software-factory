package dev.softwarefactory.requirements;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.ResponseEntity;

@RestControllerAdvice
public class RequirementApiErrors {
    @ExceptionHandler(RequirementGatherer.GathererUnavailableException.class)
    public ResponseEntity<Map<String, String>> gathererUnavailable(RequirementGatherer.GathererUnavailableException error) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("message", error.getMessage()));
    }
}
