package co.edu.udistrital.backend.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import co.edu.udistrital.backend.model.Product;
import co.edu.udistrital.backend.model.Unit;
import co.edu.udistrital.backend.repository.AuditRepository;
import co.edu.udistrital.backend.repository.ProductRepository;
import co.edu.udistrital.backend.service.OperatorService;
import co.edu.udistrital.backend.service.ProductService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ProductDtoTest {
    private static final String ID = "507f1f77bcf86cd799439011";
    private final ProductRepository products = mock(ProductRepository.class);
    private final OperatorService operator = mock(OperatorService.class);
    private final AuditRepository audits = mock(AuditRepository.class);
    private MockMvc mvc;

    private Product existing() {
        Product product = new Product("Arroz", "Granos", BigDecimal.ONE, BigDecimal.TEN, Unit.kg);
        product.setId(ID); product.setStock(BigDecimal.ZERO); product.setFraccionable(true);
        product.setCreadoEn(Instant.parse("2026-11-01T12:00:00Z"));
        return product;
    }

    @BeforeEach
    void prepare() {
        mvc = MockMvcBuilders.standaloneSetup(new ProductController(new ProductService(products, operator, audits)))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        when(operator.id()).thenReturn(new ObjectId());
        when(products.save(any(Product.class))).thenAnswer(call -> {
            Product saved = call.getArgument(0);
            saved.setId(ID);
            return saved;
        });
        when(products.findById(ID)).thenReturn(Optional.of(existing()));
    }

    @Test
    void createsFromWritableFieldsAndIgnoresInjectedPersistenceMetadata() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"nombre":" Arroz ","categoria":" Granos ","precioCompra":1,"precioVenta":10,
                 "unidad":"kg","fraccionable":true,"stock":2.5,"umbralMinimo":1,
                 "id":"attacker-id","nombreNormalizado":"attacker","creadoEn":"1900-01-01T00:00:00Z"}
                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(ID))
                .andExpect(jsonPath("$.nombre").value("Arroz"))
                .andExpect(jsonPath("$.nombreNormalizado").value("arroz"))
                .andExpect(jsonPath("$.categoriaNormalizada").value("granos"))
                .andExpect(jsonPath("$.stock").value(2.5)).andExpect(jsonPath("$.activo").value(true));
        var stored = ArgumentCaptor.forClass(Product.class);
        verify(products).save(stored.capture());
        assertTrue(stored.getValue().getCreadoEn().isAfter(Instant.parse("2026-12-01T00:00:00Z")));
        verify(audits).saveProduct(any(ObjectId.class), eq("crear_producto"), same(stored.getValue()), isNull());
    }

    @Test
    void preservesResponseFieldsWhenReadingAndSearching() throws Exception {
        when(products.findAll()).thenReturn(List.of(existing()));
        when(products.findByActivoTrueAndNombreNormalizadoContaining("arroz")).thenReturn(List.of(existing()));
        mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(ID));
        mvc.perform(get("/api/products").param("search", " ARROZ ")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].precioCompra").value(1));
        mvc.perform(get("/api/products/" + ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.unidad").value("kg"))
                .andExpect(jsonPath("$.creadoEn").exists()).andExpect(jsonPath("$.fraccionable").value(true));
    }

    @Test
    void updatesThroughDtoWithoutChangingCreationDateOrUnit() throws Exception {
        mvc.perform(put("/api/products/" + ID).contentType(MediaType.APPLICATION_JSON).content("""
                {"nombre":"Arroz nuevo","categoria":"Granos","precioCompra":2,"precioVenta":20,
                 "unidad":"kg","stock":0,"fraccionable":true,"activo":false}
                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Arroz nuevo"))
                .andExpect(jsonPath("$.activo").value(false));
        var stored = ArgumentCaptor.forClass(Product.class);
        verify(products).save(stored.capture());
        assertEquals(Instant.parse("2026-11-01T12:00:00Z"), stored.getValue().getCreadoEn());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"nombre\":\"\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"unidad\":\"unidad\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":0,\"precioVenta\":10,\"unidad\":\"unidad\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":-1,\"unidad\":\"unidad\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"stock\":-1,\"unidad\":\"unidad\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"stock\":0.5,\"unidad\":\"unidad\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"umbralMinimo\":-1,\"unidad\":\"kg\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"stock\":0.0001,\"unidad\":\"kg\"}",
        "{\"nombre\":\"P\",\"categoria\":\"\",\"precioCompra\":1,\"precioVenta\":10,\"unidad\":\"kg\"}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10}",
        "{\"nombre\":\"P\",\"categoria\":\"G\",\"precioCompra\":1,\"precioVenta\":10,\"umbralMinimo\":0.0001,\"unidad\":\"kg\"}"
    })
    void keepsBusinessValidationAtTheDtoBoundary(String payload) throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        verify(products, never()).save(any());
    }

    @Test
    void rejectsStockAndUnitChangesOnEditAndRetainsNotFoundResponse() throws Exception {
        String template = "{\"nombre\":\"Arroz\",\"categoria\":\"Granos\",\"precioCompra\":1,\"precioVenta\":10,\"unidad\":\"%s\",\"stock\":%s}";
        mvc.perform(put("/api/products/"+ID).contentType(MediaType.APPLICATION_JSON).content(template.formatted("kg", "1")))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/products/"+ID).contentType(MediaType.APPLICATION_JSON).content(template.formatted("g", "0")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/products/missing")).andExpect(status().isNotFound());
        verify(products, never()).save(any());
    }

    @Test
    void deletingAlreadyInactiveProductDoesNotDuplicateAudit() throws Exception {
        Product product = existing(); product.setActivo(false);
        when(products.findById(ID)).thenReturn(Optional.of(product));
        mvc.perform(delete("/api/products/"+ID)).andExpect(status().isNoContent());
        verify(products, never()).save(any()); verifyNoInteractions(audits);
    }
}
