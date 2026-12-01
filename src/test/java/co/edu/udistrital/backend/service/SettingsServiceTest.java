package co.edu.udistrital.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import co.edu.udistrital.backend.repository.DatabaseStatusRepository;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class SettingsServiceTest {
    private final OperatorService operator = mock(OperatorService.class);
    private final DatabaseStatusRepository database = mock(DatabaseStatusRepository.class);
    private final SettingsService service = new SettingsService(operator, database);

    private Document user() {
        return new Document("nombre", "Operador").append("usuarioNormalizado", "tendero")
                .append("rol", "tendero");
    }

    @Test
    void combinesCurrentOperatorAndDatabaseStatusWithoutChangingResponseFields() {
        when(operator.current()).thenReturn(user());
        when(database.current()).thenReturn(new DatabaseStatusRepository.Status("rs0", false));
        assertEquals(Map.of("tienda", "Tienda El Veleñito", "caja", "01", "operador", "Operador",
                "usuario", "tendero", "rol", "tendero", "replicaSet", "rs0", "primario", false),
                service.current());
    }

    @Test
    void propagatesOperatorFailureBeforeAccessingDatabaseStatus() {
        var failure = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Operador inactivo");
        when(operator.current()).thenThrow(failure);
        assertSame(failure, assertThrows(ResponseStatusException.class, service::current));
        verifyNoInteractions(database);
    }

    @Test
    void propagatesDatabaseFailure() {
        when(operator.current()).thenReturn(user());
        var failure = new IllegalStateException("Database unavailable");
        when(database.current()).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalStateException.class, service::current));
    }
}
