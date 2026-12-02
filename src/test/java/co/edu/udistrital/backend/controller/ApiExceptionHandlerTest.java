package co.edu.udistrital.backend.controller;

import static org.junit.jupiter.api.Assertions.*;
import com.mongodb.MongoException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.server.ResponseStatusException;

class ApiExceptionHandlerTest {
    final ApiExceptionHandler handler = new ApiExceptionHandler();
    @Test void credentialsAndPermissionsHaveDistinctStatusesAndDoNotExposeInternalDetails() {
        var auth = handler.unauthenticated(new BadCredentialsException("private detail"));
        assertEquals(401, auth.getStatusCode().value());
        assertFalse(auth.getBody().get("message").contains("private detail"));
        assertEquals(403, handler.forbidden(new AccessDeniedException("internal")).getStatusCode().value());
    }
    @Test void businessReasonAndStatusAreRetainedWithFallbackForMissingReason() {
        var response = handler.business(new ResponseStatusException(HttpStatus.CONFLICT, "Stock cambió"));
        assertEquals(409, response.getStatusCode().value());
        assertEquals("Stock cambió", response.getBody().get("message"));
        assertNotNull(handler.business(new ResponseStatusException(HttpStatus.NOT_FOUND)).getBody().get("message"));
    }
    @Test void validationAndDuplicateErrorsAreActionableAndDatabaseFailuresAreRetryable() {
        assertEquals(400, handler.invalid(new IllegalArgumentException("raw" )).getStatusCode().value());
        assertEquals(409, handler.duplicate(new DuplicateKeyException("raw")).getStatusCode().value());
        assertEquals(409, handler.database(new MongoException(11000, "private")).getStatusCode().value());
        var unavailable = handler.database(new MongoException(123, "private"));
        assertEquals(503, unavailable.getStatusCode().value());
        assertFalse(unavailable.getBody().get("message").contains("private"));
    }
}
