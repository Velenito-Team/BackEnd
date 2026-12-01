package co.edu.udistrital.backend.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import co.edu.udistrital.backend.service.*;
import co.edu.udistrital.backend.repository.DatabaseStatusRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

/** HTTP contracts shared by the POS frontend, independent of controller organization. */
class PosApiRoutesTest {
    private final SaleHistoryService history = mock(SaleHistoryService.class);
    private final ReportService reports = mock(ReportService.class);
    private final FixedExpenseService expenses = mock(FixedExpenseService.class);
    private final MonthlyBalanceService balances = mock(MonthlyBalanceService.class);
    private final InventoryService inventory = mock(InventoryService.class);
    private final OperatorService operator = mock(OperatorService.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(
                new SaleController(history), new ReportController(reports),
                new FixedExpenseController(expenses), new MonthlyBalanceController(balances),
                new InventoryController(inventory),
                new SettingsController(new SettingsService(operator, new DatabaseStatusRepository(mongo))))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private SaleService.Receipt receipt() {
        return new SaleService.Receipt("sale-1", Instant.parse("2026-11-30T12:00:00Z"),
                "Tienda El Veleñito", "efectivo", "confirmada", 5000, 1000L, List.of());
    }

    @Test
    void listsSalesWithAllFilters() throws Exception {
        when(history.list(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"),
                "efectivo", "confirmada", "product-1")).thenReturn(List.of(receipt()));
        mvc.perform(get("/api/sales").param("desde", "2026-11-01").param("hasta", "2026-11-30")
                .param("metodo", "efectivo").param("estado", "confirmada").param("productoId", "product-1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value("sale-1"))
                .andExpect(jsonPath("$[0].total").value(5000));
    }

    @Test
    void reportsAcceptMissingOptionalFilters() throws Exception {
        when(reports.between(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, null, null))
                .thenReturn(new ReportService.Report(1, 0, 5000, BigDecimal.valueOf(5000),
                        Map.of("efectivo", 5000L), Map.of(), List.of()));
        mvc.perform(get("/api/reports").param("desde", "2026-11-01").param("hasta", "2026-11-30"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ventas").value(1))
                .andExpect(jsonPath("$.porMedio.efectivo").value(5000));
    }

    @Test
    void returnsFixedExpenseSummary() throws Exception {
        when(expenses.summary("2026-11"))
                .thenReturn(new FixedExpenseService.MonthlySummary("2026-11", 100, List.of(), List.of()));
        mvc.perform(get("/api/fixed-expenses/summary").param("mes", "2026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mes").value("2026-11"))
                .andExpect(jsonPath("$.total").value(100));
    }

    @Test
    void returnsMonthlyBalance() throws Exception {
        when(balances.monthly("2026-11")).thenReturn(new MonthlyBalanceService.Balance(
                "2026-11", 1, 5000, 0, 100, 200, 0, 4700, false, List.of()));
        mvc.perform(get("/api/balance/monthly").param("mes", "2026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(4700))
                .andExpect(jsonPath("$.datosIncompletos").value(false));
    }

    @Test
    void exportsCsvWithOriginalContentTypeAndFilename() throws Exception {
        String csv = "mes,balance\n2026-11,4700\n";
        when(balances.exportCsv("2026-11")).thenReturn(csv);
        mvc.perform(get("/api/balance/monthly/export").param("mes", "2026-11"))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=balance-2026-11.csv"))
                .andExpect(content().string(csv));
    }

    @Test
    void reopensReceiptWithToken() throws Exception {
        when(history.open("sale-1")).thenReturn(new SaleService.CreatedReceipt(receipt(), "public-token"));
        mvc.perform(post("/api/sales/sale-1/receipt"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").value("public-token"))
                .andExpect(jsonPath("$.comprobante.id").value("sale-1"));
    }

    @Test
    void cancelsWithUnmodifiedReason() throws Exception {
        when(history.cancel("sale-1", "Error de registro")).thenReturn(receipt());
        mvc.perform(post("/api/sales/sale-1/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Error de registro\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("sale-1"));
        verify(history).cancel("sale-1", "Error de registro");
    }

    @Test
    void receivesStockWithUuidAndOriginalResponseStatus() throws Exception {
        UUID key = UUID.fromString("6c614d8b-8350-4516-a0d3-278cfadcbf12");
        var entry = new InventoryService.Entry("product-1", new BigDecimal("2.5"),
                new BigDecimal("1000"), "provider-1");
        when(inventory.receive(entry, key)).thenReturn("receipt-1");
        mvc.perform(post("/api/inventory/receipts").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"productoId":"product-1","cantidad":2.5,"costoUnitario":1000,"proveedorId":"provider-1"}
                        """))
                .andExpect(status().isOk()).andExpect(content().json("{\"id\":\"receipt-1\"}"));
        verify(inventory).receive(entry, key);
    }

    @Test
    void rejectsMalformedIdempotencyKeyBeforeCallingService() throws Exception {
        mvc.perform(post("/api/inventory/receipts").header("Idempotency-Key", "invalid")
                .contentType(MediaType.APPLICATION_JSON).content("{\"productoId\":\"product-1\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(inventory);
    }

    @Test
    void returnsSettingsWithSameKeysAndValues() throws Exception {
        when(operator.current()).thenReturn(new Document("nombre", "Operador")
                .append("usuarioNormalizado", "admin").append("rol", "administrador"));
        when(mongo.executeCommand(new Document("hello", 1)))
                .thenReturn(new Document("setName", "rs0").append("isWritablePrimary", true));
        mvc.perform(get("/api/settings")).andExpect(status().isOk()).andExpect(content().json("""
                {"tienda":"Tienda El Veleñito","caja":"01","operador":"Operador","usuario":"admin",
                 "rol":"administrador","replicaSet":"rs0","primario":true}
                """));
    }

    @Test
    void preservesBusinessErrorResponse() throws Exception {
        when(history.cancel("sale-1", "Error"))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "La caja ya está cerrada."));
        mvc.perform(post("/api/sales/sale-1/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Error\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("La caja ya está cerrada."));
    }
}
