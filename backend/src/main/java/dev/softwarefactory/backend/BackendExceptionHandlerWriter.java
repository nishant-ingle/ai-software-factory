package dev.softwarefactory.backend;

import org.springframework.stereotype.Component;

/** Supplies a consistent validation and not-found response shared by generated CRUD endpoints. */
@Component
public class BackendExceptionHandlerWriter {
    public String create() {
        return """
                package generated.app;

                import java.util.Map;
                import java.util.stream.Collectors;
                import org.springframework.http.HttpStatus;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.MethodArgumentNotValidException;
                import org.springframework.web.bind.annotation.ExceptionHandler;
                import org.springframework.web.bind.annotation.RestControllerAdvice;
                import org.springframework.web.server.ResponseStatusException;

                @RestControllerAdvice
                public class ApiExceptionHandler {
                    public record ApiError(String message, Map<String, String> fieldErrors) {}

                    @ExceptionHandler(MethodArgumentNotValidException.class)
                    public ResponseEntity<ApiError> invalidInput(MethodArgumentNotValidException error) {
                        Map<String, String> fields = error.getBindingResult().getFieldErrors().stream()
                                .collect(Collectors.toMap(item -> item.getField(), item -> item.getDefaultMessage(),
                                        (first, ignored) -> first));
                        return ResponseEntity.badRequest().body(new ApiError("Validation failed", fields));
                    }

                    @ExceptionHandler(ResponseStatusException.class)
                    public ResponseEntity<ApiError> requestStatus(ResponseStatusException error) {
                        HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
                        return ResponseEntity.status(status).body(new ApiError(error.getReason(), Map.of()));
                    }
                }
                """;
    }
}
