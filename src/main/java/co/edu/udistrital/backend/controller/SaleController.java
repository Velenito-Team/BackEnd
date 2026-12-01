package co.edu.udistrital.backend.controller;

import co.edu.udistrital.backend.service.SaleHistoryService;
import co.edu.udistrital.backend.service.SaleService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sales")
public class SaleController {
    private final SaleHistoryService history;

    public SaleController(SaleHistoryService history) {
        this.history = history;
    }

    @GetMapping
    public List<SaleService.Receipt> sales(@RequestParam LocalDate desde, @RequestParam LocalDate hasta,
            @RequestParam(required = false) String metodo, @RequestParam(required = false) String estado,
            @RequestParam(required = false) String productoId) {
        return history.list(desde, hasta, metodo, estado, productoId);
    }

    @PostMapping("/{id}/receipt")
    public SaleService.CreatedReceipt receipt(@PathVariable String id) {
        return history.open(id);
    }

    public record Cancellation(String motivo) { }

    @PostMapping("/{id}/cancel")
    public SaleService.Receipt cancel(@PathVariable String id, @RequestBody Cancellation request) {
        return history.cancel(id, request.motivo());
    }
}
