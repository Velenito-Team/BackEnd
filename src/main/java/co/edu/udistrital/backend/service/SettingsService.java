package co.edu.udistrital.backend.service;

import co.edu.udistrital.backend.repository.DatabaseStatusRepository;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class SettingsService {
    private final OperatorService operator;
    private final DatabaseStatusRepository database;

    public SettingsService(OperatorService operator, DatabaseStatusRepository database) {
        this.operator = operator;
        this.database = database;
    }

    public Map<String, Object> current() {
        var user = operator.current();
        var status = database.current();
        return Map.of("tienda", "Tienda El Veleñito", "caja", "01",
                "operador", user.getString("nombre"), "usuario", user.getString("usuarioNormalizado"),
                "rol", user.getString("rol"), "replicaSet", status.replicaSet(),
                "primario", status.primary());
    }
}
