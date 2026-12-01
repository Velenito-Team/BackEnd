package co.edu.udistrital.backend.controller;

import co.edu.udistrital.backend.service.MonthlyBalanceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/balance/monthly")
public class MonthlyBalanceController {
    private final MonthlyBalanceService balances;

    public MonthlyBalanceController(MonthlyBalanceService balances) {
        this.balances = balances;
    }

    @GetMapping
    public MonthlyBalanceService.Balance monthlyBalance(@RequestParam String mes) {
        return balances.monthly(mes);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    public ResponseEntity<String> exportMonthlyBalance(@RequestParam String mes) {
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=balance-" + mes + ".csv")
                .body(balances.exportCsv(mes));
    }
}
