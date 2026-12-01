package co.edu.udistrital.backend.controller;

import co.edu.udistrital.backend.service.InventoryService;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {
    private final InventoryService inventory;

    public InventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @PostMapping("/receipts")
    public Map<String, String> receive(@RequestBody InventoryService.Entry entry,
            @RequestHeader("Idempotency-Key") UUID key) {
        return Map.of("id", inventory.receive(entry, key));
    }
}
