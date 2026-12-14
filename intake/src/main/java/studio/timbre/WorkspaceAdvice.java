package studio.timbre;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = WorkspaceController.class)
final class WorkspaceAdvice {
    record Error(String code, String message) {}

    @ExceptionHandler(WorkspaceError.class)
    ResponseEntity<Error> failure(WorkspaceError error) {
        return ResponseEntity.status(error.status).body(new Error(error.code, error.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Error> invalidJson(HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest().body(new Error("invalid_json",
            "Use the documented fields and value types. Prices, identity and decisions are assigned by the service."));
    }
}
