package co.edu.udistrital.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.udistrital.backend.config.SecurityConfiguration;
import co.edu.udistrital.backend.repository.UserRepository;
import co.edu.udistrital.backend.service.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {SaleController.class, ReportController.class, FixedExpenseController.class,
        MonthlyBalanceController.class, InventoryController.class, SettingsController.class})
@Import({SecurityConfiguration.class, ControllerSecurityTest.SecurityTestConfiguration.class})
class ControllerSecurityTest {
    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class SecurityTestConfiguration { }

    @Autowired MockMvc mvc;
    @MockitoBean SaleHistoryService history;
    @MockitoBean ReportService reports;
    @MockitoBean FixedExpenseService expenses;
    @MockitoBean MonthlyBalanceService balances;
    @MockitoBean InventoryService inventory;
    @MockitoBean SettingsService settings;
    @MockitoBean UserRepository users;

    private MockHttpSession session(String role) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "operator", "", List.of(new SimpleGrantedAuthority(role))));
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }

    @Test
    void anonymousRequestsStillRequireLogin() throws Exception {
        mvc.perform(get("/api/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/balance/monthly").param("mes", "2026-11"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cashierCanStillReadSalesReportsAndSettings() throws Exception {
        var session = session("cajero");
        when(settings.current()).thenReturn(Map.of("rol", "cajero"));
        mvc.perform(get("/api/settings").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/sales").session(session)
                .param("desde", "2026-11-01").param("hasta", "2026-11-30")).andExpect(status().isOk());
        mvc.perform(get("/api/reports").session(session)
                .param("desde", "2026-11-01").param("hasta", "2026-11-30")).andExpect(status().isOk());
    }

    @Test
    void cashierCannotAccessManagementRoutes() throws Exception {
        var session = session("cajero");
        mvc.perform(get("/api/balance/monthly").session(session).param("mes", "2026-11"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/balance/monthly/export").session(session).param("mes", "2026-11"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/fixed-expenses/summary").session(session).param("mes", "2026-11"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/sales/sale-1/receipt").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/sales/sale-1/cancel").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Error\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/inventory/receipts").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void administratorAndShopkeeperKeepManagementAccess() throws Exception {
        when(inventory.receive(any(), any())).thenReturn("receipt-1");
        when(balances.exportCsv("2026-11")).thenReturn("mes,balance\n2026-11,0\n");
        for (String role : List.of("administrador", "tendero")) {
            var session = session(role);
            mvc.perform(get("/api/balance/monthly").session(session).param("mes", "2026-11"))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/balance/monthly/export").session(session).param("mes", "2026-11"))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/fixed-expenses/summary").session(session).param("mes", "2026-11"))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/sales/sale-1/receipt").session(session)).andExpect(status().isOk());
            mvc.perform(post("/api/sales/sale-1/cancel").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Error\"}"))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/inventory/receipts").session(session)
                    .header("Idempotency-Key", "6c614d8b-8350-4516-a0d3-278cfadcbf12")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"productoId\":\"product-1\"}"))
                    .andExpect(status().isOk());
        }
    }
}
