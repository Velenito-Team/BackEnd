package co.edu.udistrital.backend.service;

import static org.assertj.core.api.Assertions.*;
import static com.mongodb.client.model.Filters.eq;
import co.edu.udistrital.backend.TestcontainersConfiguration;
import co.edu.udistrital.backend.model.PaymentMethod;
import co.edu.udistrital.backend.model.Product;
import co.edu.udistrital.backend.model.Unit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;

@SpringBootTest(properties = {"spring.docker.compose.enabled=false", "velenito.pos.user=pruebas",
        "velenito.pos.seed-default-users=false", "velenito.receipt.secret=integration-test-only-secret-at-least-32-characters"})
@Import(TestcontainersConfiguration.class)
class BackofficeWorkflowIntegrationTest {
    @Autowired MongoTemplate mongo;
    @Autowired ProductService products;
    @Autowired SaleService sales;
    @Autowired SaleHistoryService history;
    @Autowired CreditService credits;
    @Autowired CreditPaymentService payments;
    @Autowired InventoryService inventory;
    @Autowired ProviderService providers;
    @Autowired ExpenseService expenses;
    @Autowired FixedExpenseService fixed;
    @Autowired CashClosingService cash;
    @Autowired DailyBalanceService daily;
    @Autowired MonthlyBalanceService monthly;
    @Autowired ReportService reports;
    final String day = LocalDate.now(ZoneId.of("America/Bogota")).toString();
    final String month = day.substring(0, 7);
    String productId;

    @BeforeEach void prepareDisposableDatabase() {
        // The Spring context connects exclusively to its disposable Testcontainers replica set.
        for (String name : List.of("productos", "usuarios", "auditoria", "cajasDia", "cierresCaja", "ventas",
                "operaciones", "enlacesComprobante", "clientesFiado", "autorizacionesDatos", "deudasFiado",
                "abonosFiado", "comprobantesAbono", "movimientosCaja", "recepciones", "proveedores",
                "gastosFijos", "conceptosGastoFijo")) mongo.getCollection(name).deleteMany(new Document());
        mongo.getCollection("usuarios").insertOne(new Document("_id", new ObjectId())
                .append("usuarioNormalizado", "pruebas").append("usuario", "pruebas")
                .append("nombre", "Operador de pruebas").append("activo", true).append("rol", "administrador"));
        Product product = new Product("Arroz QA", "Granos", new BigDecimal("800"), new BigDecimal("1000"), Unit.kg);
        product.setFraccionable(true); product.setStock(BigDecimal.TEN);
        productId = products.create(product).getId();
        cash.open(new CashClosingService.OpenRequest(day, "01", 10000));
    }

    SaleService.CreatedReceipt sell(String quantity, PaymentMethod method, String customer) {
        return sales.saveInvoice(new SaleService.InvoiceRequest(
                List.of(new SaleService.RequestedLine(productId, new BigDecimal(quantity))),
                method, method == PaymentMethod.efectivo ? new BigDecimal("10000") : null, customer), UUID.randomUUID());
    }

    @Test void reconcilesAllPaymentMethodsCreditInventoryAndExpensesWithoutCountingBaseOrPendingDebt() {
        sell("2", PaymentMethod.efectivo, null);
        sell("1", PaymentMethod.nequi, null);
        sell("0.125", PaymentMethod.daviplata, null);
        var customer = credits.create(new CreditService.CustomerRequest("Cliente QA", null, true, "Consentimiento de prueba"));
        sell("0.5", PaymentMethod.fiado, customer.id());
        var debt = credits.credits(customer.id()).getFirst();
        var payment = payments.pay(customer.id(), new CreditPaymentService.PaymentRequest(debt.id(), 200, "efectivo"));
        assertThat(payment.saldoRestante()).isEqualTo(300);
        assertThat(credits.customers().getFirst().saldo()).isEqualTo(300);
        var provider = providers.create(new ProviderService.CreateRequest("Proveedor QA", "3001234567"));
        assertThat(providers.list()).extracting(ProviderService.ProviderView::id).contains(provider.id());
        UUID receiptKey = UUID.randomUUID();
        var entry = new InventoryService.Entry(productId, new BigDecimal("3"), new BigDecimal("800"), provider.id());
        String reception = inventory.receive(entry, receiptKey);
        assertThat(inventory.receive(entry, receiptKey)).isEqualTo(reception);
        expenses.save(new ExpenseService.ExpenseRequest(day, "efectivo", 50, "Transporte QA", provider.id()));
        fixed.save(new FixedExpenseService.FixedExpenseRequest("Arriendo QA", 100, month, 15));
        assertThat(fixed.summary(month).total()).isEqualTo(100);
        assertThat(products.findById(productId).getStock()).isEqualByComparingTo("9.375");
        var closing = cash.close(new CashClosingService.CloseRequest(day, "01", 12140));
        assertThat(closing.resumen().efectivoEsperado()).isEqualTo(12150);
        assertThat(closing.resumen().diferencia()).isEqualTo(-10);
        assertThat(daily.get(day, "01").flujoOperativoNeto()).isEqualTo(3275);
        assertThat(monthly.monthly(month).balance()).isEqualTo(3175);
        cash.rectify(closing.id(), new CashClosingService.RectificationRequest(12150, "Reconteo QA"));
        assertThat(monthly.monthly(month).diasCerrados()).isEqualTo(1);
        assertThat(monthly.monthly(month).diferenciaCaja()).isZero();
        assertThat(monthly.monthly(month).balance()).isEqualTo(3175);
        assertThat(monthly.exportCsv(month)).contains("3175");
        assertThat(reports.between(LocalDate.parse(day), LocalDate.parse(day), "nequi", "confirmada", productId).total()).isEqualTo(1000);
        assertThat(history.list(LocalDate.parse(day), LocalDate.parse(day), null, null, null)).hasSize(4);
    }

    @Test void cancellationRestoresInventoryAndReversesCashOnlyOnceAndUpdatesPublicReceipt() {
        var sale = sell("2", PaymentMethod.efectivo, null);
        assertThat(history.cancel(sale.comprobante().id(), "Error de captura").estado()).isEqualTo("anulada");
        history.cancel(sale.comprobante().id(), "Reintento");
        assertThat(products.findById(productId).getStock()).isEqualByComparingTo("10");
        assertThat(mongo.getCollection("movimientosCaja").countDocuments(eq("tipo", "reversion_venta"))).isEqualTo(1);
        assertThat(sales.readReceipt(sale.token()).estado()).isEqualTo("anulada");
        assertThat(cash.close(new CashClosingService.CloseRequest(day, "01", 10000)).resumen().efectivoEsperado()).isEqualTo(10000);
    }

    @Test void unpaidCreditCanBeCancelledButPartiallyPaidCreditAndClosedDaySalesCannot() {
        var customer = credits.create(new CreditService.CustomerRequest("Cliente QA", "300", true, "Consentimiento"));
        var unpaid = sell("1", PaymentMethod.fiado, customer.id());
        history.cancel(unpaid.comprobante().id(), "Corrección");
        assertThat(credits.customers().getFirst().saldo()).isZero();
        var paid = sell("1", PaymentMethod.fiado, customer.id());
        var debt = credits.credits(customer.id()).stream().filter(c -> c.saldo() > 0).findFirst().orElseThrow();
        payments.pay(customer.id(), new CreditPaymentService.PaymentRequest(debt.id(), 100, "nequi"));
        assertThatThrownBy(() -> history.cancel(paid.comprobante().id(), "No permitido")).hasMessageContaining("abonos");
        var cashSale = sell("1", PaymentMethod.efectivo, null);
        cash.close(new CashClosingService.CloseRequest(day, "01", 11000));
        assertThatThrownBy(() -> history.cancel(cashSale.comprobante().id(), "Tarde")).hasMessageContaining("cerrada");
        assertThat(products.findById(productId).getStock()).isEqualByComparingTo("8");
    }

    @Test void rejectedReceiptsRollbackStockAndReusingReceptionKeyCannotChangeQuantity() {
        var entry = new InventoryService.Entry(productId, BigDecimal.ONE, BigDecimal.ONE, null);
        UUID key = UUID.randomUUID();
        inventory.receive(entry, key);
        assertThatThrownBy(() -> inventory.receive(new InventoryService.Entry(productId, BigDecimal.TEN, BigDecimal.ONE, null), key))
                .hasMessageContaining("otra recepción");
        assertThatThrownBy(() -> sell("100", PaymentMethod.efectivo, null)).isInstanceOf(RuntimeException.class);
        assertThat(products.findById(productId).getStock()).isEqualByComparingTo("11");
        assertThat(mongo.getCollection("ventas").countDocuments()).isZero();
    }
}
