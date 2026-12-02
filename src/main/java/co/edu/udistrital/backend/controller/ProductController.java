package co.edu.udistrital.backend.controller;

import co.edu.udistrital.backend.dto.ProductRequest;
import co.edu.udistrital.backend.dto.ProductView;
import co.edu.udistrital.backend.service.ProductService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    public List<ProductView> findAll(@RequestParam(required = false) String search) {
        return service.listProducts(search);
    }

    @GetMapping("/{id}")
    public ProductView findById(@PathVariable String id) {
        return service.getProduct(id);
    }

    @PostMapping
    public ResponseEntity<ProductView> create(@RequestBody ProductRequest product) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createProduct(product));
    }

    @PutMapping("/{id}")
    public ProductView update(@PathVariable String id, @RequestBody ProductRequest product) {
        return service.updateProduct(id, product);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
