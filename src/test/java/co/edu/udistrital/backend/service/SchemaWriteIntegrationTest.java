package co.edu.udistrital.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.mongodb.client.model.Filters.eq;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import co.edu.udistrital.backend.TestcontainersConfiguration;
import co.edu.udistrital.backend.model.Product;
import co.edu.udistrital.backend.model.Unit;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationOptions;

// Production validation rules, applied only to a disposable Testcontainers database.
@SpringBootTest(properties = {"spring.docker.compose.enabled=false", "velenito.pos.user=pruebas"})
@Import(TestcontainersConfiguration.class)
class SchemaWriteIntegrationTest {
    @Autowired MongoTemplate mongo;
    @Autowired ProductService products;
    @Autowired CashClosingService closings;
    @Autowired DailyBalanceService balances;

    @BeforeEach
    void applyStrictSchemas() throws Exception {
        try (var resource = getClass().getResourceAsStream("/write-validation-schemas.json")) {
            Document schemas = Document.parse(new String(resource.readAllBytes(), StandardCharsets.UTF_8));
            for (String name : schemas.keySet()) {
                mongo.getCollection(name).drop();
                mongo.getDb().createCollection(name, new CreateCollectionOptions().validationOptions(
                        new ValidationOptions().validator(schemas.get(name, Document.class))));
            }
        }
        mongo.getCollection("usuarios").deleteMany(new Document());
        mongo.getCollection("usuarios").insertOne(new Document("_id", new ObjectId())
                .append("usuarioNormalizado", "pruebas").append("activo", true).append("rol", "administrador"));
    }

    @Test
    void createsAndEditsProductWithSchemaValidAudit() {
        Product product = products.create(product("Prueba de producto"));
        Document created = mongo.getCollection("auditoria").find(eq("accion", "crear_producto")).first();
        assertThat(created).isNotNull().doesNotContainKeys("anterior", "motivo");
        assertThat(created.get("nuevo", Document.class).getString("nombre")).isEqualTo("Prueba de producto");

        Product updated = product("Producto actualizado");
        products.update(product.getId(), updated);
        Document edited = mongo.getCollection("auditoria").find(eq("accion", "editar_producto")).first();
        assertThat(edited.get("anterior", Document.class).getString("nombre")).isEqualTo("Prueba de producto");
        assertThat(edited).doesNotContainKey("motivo");
        products.delete(product.getId());
        assertThat(products.findById(product.getId()).isActivo()).isFalse();
    }

    @Test
    void closesAndRectifiesUsingTheDateFromCashDay() {
        String day = "2026-11-30";
        closings.open(new CashClosingService.OpenRequest(day, "01", 10000));
        var closing = closings.close(new CashClosingService.CloseRequest(day, "01", 10000));
        assertThat(closing.dia()).isEqualTo(day);
        assertThat(closing.resultado()).isEqualTo("cuadrada");
        assertThat(mongo.getCollection("cierresCaja").find().first()).doesNotContainKey("dia");
        assertThat(balances.get(day, "01").cierreId()).isEqualTo(closing.id());

        var rectified = closings.rectify(closing.id(), new CashClosingService.RectificationRequest(11000, "Reconteo"));
        assertThat(rectified.dia()).isEqualTo(day);
        assertThat(rectified.revision()).isEqualTo(2);
        assertThat(rectified.resumen().diferencia()).isEqualTo(1000);
        assertThat(balances.get(day, "01").cierreId()).isEqualTo(rectified.id());
        assertThat(mongo.getCollection("auditoria").find(eq("accion", "rectificar_cierre")).first()).isNotNull();
    }

    @Test
    void auditFailureRollsBackProductCreation() {
        // Force an audit failure to ensure the product and its audit remain atomic.
        mongo.getDb().runCommand(new Document("collMod", "auditoria")
                .append("validator", new Document("accion", "never-allowed")));
        assertThatThrownBy(() -> products.create(product("Debe revertirse"))).isInstanceOf(RuntimeException.class);
        assertThat(mongo.getCollection("productos").countDocuments()).isZero();
    }

    private Product product(String name) {
        return new Product(name, "Pruebas", BigDecimal.ONE, BigDecimal.TEN, Unit.unidad);
    }
}
