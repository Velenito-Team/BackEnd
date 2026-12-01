package co.edu.udistrital.backend.controller;

import co.edu.udistrital.backend.service.ReportService;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
public class ReportController {
    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public ReportService.Report report(@RequestParam LocalDate desde, @RequestParam LocalDate hasta,
            @RequestParam(required = false) String metodo, @RequestParam(required = false) String estado,
            @RequestParam(required = false) String productoId) {
        return reports.between(desde, hasta, metodo, estado, productoId);
    }
}
