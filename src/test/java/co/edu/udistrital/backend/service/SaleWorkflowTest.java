package co.edu.udistrital.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import co.edu.udistrital.backend.model.PaymentMethod;
import co.edu.udistrital.backend.repository.SaleRepository;
import com.mongodb.*;
import com.mongodb.client.*;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

/** Transaction orchestration and business failures, without a database or network. */
@SuppressWarnings("unchecked")
class SaleWorkflowTest {
    private static final String SECRET = "a-test-secret-with-at-least-32-bytes";
    private static final ObjectId PRODUCT = new ObjectId("507f1f77bcf86cd799439011");
    private static final ObjectId ACTOR = new ObjectId("507f1f77bcf86cd799439012");
    private static final ObjectId CUSTOMER = new ObjectId("507f1f77bcf86cd799439013");
    private final SaleRepository repository = mock(SaleRepository.class);
    private final MongoDatabase database = mock(MongoDatabase.class);
    private final MongoClient client = mock(MongoClient.class);
    private final ClientSession session = mock(ClientSession.class);
    private final Map<String, MongoCollection<Document>> collections = new HashMap<>();
    private SaleService service;

    private MongoCollection<Document> collection(String name) { return collections.get(name); }

    private void find(String name, Document result, boolean inSession) {
        FindIterable<Document> query = mock(FindIterable.class);
        when(query.first()).thenReturn(result);
        if (inSession) when(collection(name).find(eq(session), any(Bson.class))).thenReturn(query);
        else when(collection(name).find(any(Bson.class))).thenReturn(query);
    }

    private Document product(boolean fractional, BigDecimal price) {
        return new Document("_id", PRODUCT).append("activo", true).append("nombre", "Arroz")
                .append("unidad", "kg").append("precioVenta", new Decimal128(price))
                .append("fraccionable", fractional).append("stock", new Decimal128(BigDecimal.TEN));
    }

    private SaleService.InvoiceRequest request(PaymentMethod method, BigDecimal received) {
        return new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), BigDecimal.ONE)),
                method, received, method == PaymentMethod.fiado ? CUSTOMER.toHexString() : null);
    }

    private Document savedSale(ObjectId id) {
        return new Document("_id", id).append("fecha", Date.from(Instant.parse("2026-12-02T12:00:00Z")))
                .append("metodo", "efectivo").append("estado", "confirmada").append("total", 1000L)
                .append("cambio", 0L).append("comprobante", new Document("tienda", "Tienda El Veleñito"))
                .append("lineas", List.of(new Document("productoId", PRODUCT).append("nombre", "Arroz")
                        .append("unidad", "kg").append("cantidad", new Decimal128(BigDecimal.ONE))
                        .append("precioUnitario", new Decimal128(BigDecimal.valueOf(1000))).append("subtotal", 1000L)));
    }

    @BeforeEach
    void prepare() {
        for (String name : List.of("ventas", "operaciones", "usuarios", "cajasDia", "productos",
                "clientesFiado", "autorizacionesDatos", "deudasFiado", "movimientosCaja", "enlacesComprobante"))
            collections.put(name, mock(MongoCollection.class));
        when(repository.collection(anyString())).thenAnswer(call -> collection(call.getArgument(0)));
        when(repository.database()).thenReturn(database);
        when(database.runCommand(any(Document.class))).thenReturn(new Document("setName", "rs0"));
        when(repository.client()).thenReturn(client);
        when(client.startSession()).thenReturn(session);
        when(session.withTransaction(any(TransactionBody.class)))
                .thenAnswer(call -> ((TransactionBody<?>) call.getArgument(0)).execute());
        find("usuarios", new Document("_id", ACTOR), false);
        find("operaciones", null, true);
        when(collection("cajasDia").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("_id", new ObjectId()).append("estado", "abierta"));
        when(collection("productos").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(product(true, BigDecimal.valueOf(1000)));
        service = new SaleService(repository, "admin", SECRET);
    }

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void cashSaleCalculatesChangeAndRecordsOneAtomicMovementAndOperation() {
        var result = service.saveInvoice(request(PaymentMethod.efectivo, BigDecimal.valueOf(1500)), UUID.randomUUID());
        assertEquals(1000, result.comprobante().total());
        assertEquals(500L, result.comprobante().cambio());
        assertTrue(result.token().matches("[a-f0-9]{64}"));
        var sale = ArgumentCaptor.forClass(Document.class);
        verify(collection("ventas")).insertOne(eq(session), sale.capture());
        assertEquals(ACTOR, sale.getValue().getObjectId("por"));
        verify(collection("movimientosCaja")).insertOne(eq(session), any(Document.class));
        verify(collection("operaciones")).insertOne(eq(session), any(Document.class));
        verify(collection("enlacesComprobante")).insertOne(eq(session), any(Document.class));
        verify(collection("deudasFiado"), never()).insertOne(any(ClientSession.class), any(Document.class));
        verify(session).close();
    }

    @ParameterizedTest
    @MethodSource("electronicMethods")
    void electronicSaleDoesNotInventCashChange(PaymentMethod method) {
        var result = service.saveInvoice(request(method, null), UUID.randomUUID());
        assertNull(result.comprobante().cambio());
        assertEquals(method.name(), result.comprobante().metodo());
        var movement = ArgumentCaptor.forClass(Document.class);
        verify(collection("movimientosCaja")).insertOne(eq(session), movement.capture());
        assertEquals(method.name(), movement.getValue().getString("medio"));
    }
    static Stream<PaymentMethod> electronicMethods() { return Stream.of(PaymentMethod.nequi, PaymentMethod.daviplata); }

    @Test
    void creditSaleRequiresAuthorizationAndCreatesDebtWithoutACashMovement() {
        ObjectId authorization = new ObjectId();
        find("clientesFiado", new Document("autorizacionVigenteId", authorization), true);
        find("autorizacionesDatos", new Document("decision", "concedida"), true);
        var result = service.saveInvoice(request(PaymentMethod.fiado, null), UUID.randomUUID());
        assertEquals("fiado", result.comprobante().metodo());
        verify(collection("clientesFiado")).updateOne(eq(session), any(Bson.class), any(Bson.class));
        var debt = ArgumentCaptor.forClass(Document.class);
        verify(collection("deudasFiado")).insertOne(eq(session), debt.capture());
        assertEquals(CUSTOMER, debt.getValue().getObjectId("clienteId"));
        assertEquals(1000L, debt.getValue().getLong("saldo"));
        verify(collection("movimientosCaja"), never()).insertOne(any(ClientSession.class), any(Document.class));
    }

    @Test
    void rejectsCreditCustomerWithoutCurrentAuthorization() {
        find("clientesFiado", new Document(), true);
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.fiado, null), UUID.randomUUID())).getStatusCode().value());
        verify(collection("ventas"), never()).insertOne(any(ClientSession.class), any(Document.class));
    }

    @Test
    void rejectsMissingAuthorizationDocument() {
        find("clientesFiado", new Document("autorizacionVigenteId", new ObjectId()), true);
        find("autorizacionesDatos", null, true);
        assertThrows(ResponseStatusException.class, () -> service.saveInvoice(request(PaymentMethod.fiado, null), UUID.randomUUID()));
    }

    @Test
    void mergesRepeatedProductsAndRoundsFractionalSubtotalsInPesos() {
        var invoice = new SaleService.InvoiceRequest(List.of(
                new SaleService.RequestedLine(PRODUCT.toHexString(), new BigDecimal("0.125")),
                new SaleService.RequestedLine(PRODUCT.toHexString(), new BigDecimal("0.125"))), PaymentMethod.efectivo, null, null);
        when(collection("productos").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(product(true, new BigDecimal("101")));
        var receipt = service.saveInvoice(invoice, UUID.randomUUID()).comprobante();
        assertEquals(25, receipt.total());
        assertEquals(0L, receipt.cambio());
        assertEquals(1, receipt.lineas().size());
        assertEquals(new BigDecimal("0.250"), receipt.lineas().getFirst().cantidad());
        verify(collection("productos"), times(1)).findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void rejectsInsufficientStock() {
        when(collection("productos").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
    }

    @Test
    void rejectsClosedCashDay() {
        when(collection("cajasDia").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("estado", "cerrada"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
        verifyNoInteractions(collection("productos"));
    }

    @Test
    void rejectsFractionalQuantityForWholeUnitProduct() {
        when(collection("productos").findOneAndUpdate(eq(session), any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(product(false, BigDecimal.TEN));
        var invoice = new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), new BigDecimal("0.5"))), PaymentMethod.efectivo, null, null);
        assertThrows(ResponseStatusException.class, () -> service.saveInvoice(invoice, UUID.randomUUID()));
    }

    @Test
    void rejectsInsufficientCashReceived() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, BigDecimal.ONE), UUID.randomUUID())).getStatusCode().value());
    }

    @Test
    void returnsOriginalReceiptForIdenticalIdempotentRetry() {
        ObjectId saleId = new ObjectId();
        String hash = SaleService.sha256("efectivo:1000:null:{" + PRODUCT + "=1}");
        find("operaciones", new Document("solicitudHash", hash).append("resultadoId", saleId), true);
        find("ventas", savedSale(saleId), false);
        assertEquals(saleId.toHexString(), service.saveInvoice(request(PaymentMethod.efectivo, BigDecimal.valueOf(1000)), UUID.randomUUID()).comprobante().id());
        verify(collection("ventas"), never()).insertOne(any(ClientSession.class), any(Document.class));
        verifyNoInteractions(collection("productos"));
    }

    @Test
    void rejectsReusedKeyForADifferentPayload() {
        find("operaciones", new Document("solicitudHash", "other"), true);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
    }

    @Test
    void rejectsMissingOperatorAndShortReceiptSecretBeforeWriting() {
        assertThrows(ResponseStatusException.class, () -> new SaleService(repository, "", SECRET)
                .saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID()));
        assertThrows(ResponseStatusException.class, () -> new SaleService(repository, "admin", "short")
                .saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID()));
        verifyNoInteractions(client);
    }

    @Test
    void authenticatedOperatorOverridesConfiguredOperator() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(" Cajero ", "", List.of()));
        service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID());
        var filter = ArgumentCaptor.forClass(Bson.class);
        verify(collection("usuarios")).find(filter.capture());
        assertTrue(filter.getValue().toBsonDocument(Document.class, MongoClientSettings.getDefaultCodecRegistry()).toJson().contains("cajero"));
    }

    @Test
    void rejectsInactiveOperator() {
        find("usuarios", null, false);
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
    }

    @Test
    void readsPublicReceiptAndRejectsMalformedOrUnknownToken() {
        ObjectId id = new ObjectId();
        String token = "a".repeat(64);
        find("enlacesComprobante", new Document("ventaId", id), false);
        find("ventas", savedSale(id), false);
        assertEquals(id.toHexString(), service.readReceipt(token).id());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.readReceipt("bad-token")).getStatusCode().value());
        find("enlacesComprobante", null, false);
        assertThrows(ResponseStatusException.class, () -> service.readReceipt(token));
    }

    @Test
    void renewsReceiptLinkWithStableTokenAndThirtyDayExpiry() {
        ObjectId id = new ObjectId();
        find("ventas", savedSale(id), false);
        var result = service.renew(id, ACTOR);
        assertTrue(result.token().matches("[a-f0-9]{64}"));
        verify(collection("enlacesComprobante")).updateOne(any(Bson.class), any(Bson.class), any(com.mongodb.client.model.UpdateOptions.class));
        assertEquals(result.token(), service.renew(id, ACTOR).token());
    }

    @Test
    void rejectsRenewalOfMissingSaleOrWithoutSecret() {
        find("ventas", null, false);
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.renew(new ObjectId(), ACTOR)).getStatusCode().value());
        find("ventas", savedSale(new ObjectId()), false);
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> new SaleService(repository, "admin", "short").renew(new ObjectId(), ACTOR)).getStatusCode().value());
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void rejectsInvalidInvoicesBeforeDatabaseAccess(SaleService.InvoiceRequest invoice) {
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(invoice, UUID.randomUUID())).getStatusCode().value());
        verifyNoInteractions(database);
    }

    static Stream<SaleService.InvoiceRequest> invalidRequests() {
        List<SaleService.InvoiceRequest> requests = new ArrayList<>();
        requests.add(null);
        requests.add(new SaleService.InvoiceRequest(null, PaymentMethod.efectivo, null, null));
        requests.add(new SaleService.InvoiceRequest(List.of(), PaymentMethod.efectivo, null, null));
        requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), BigDecimal.ONE)), null, null, null));
        requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), BigDecimal.ONE)), PaymentMethod.fiado, null, "bad"));
        requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), BigDecimal.ONE)), PaymentMethod.nequi, BigDecimal.TEN, null));
        for (BigDecimal quantity : Arrays.asList(null, BigDecimal.ZERO, BigDecimal.ONE.negate(), new BigDecimal("0.0001"), BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)))
            requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(PRODUCT.toHexString(), quantity)), PaymentMethod.efectivo, null, null));
        requests.add(new SaleService.InvoiceRequest(Arrays.asList((SaleService.RequestedLine) null), PaymentMethod.efectivo, null, null));
        requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine(null, BigDecimal.ONE)), PaymentMethod.efectivo, null, null));
        requests.add(new SaleService.InvoiceRequest(List.of(new SaleService.RequestedLine("bad", BigDecimal.ONE)), PaymentMethod.efectivo, null, null));
        return requests.stream();
    }

    @Test
    void rejectsFractionalNegativeOrOverflowingCashAmounts() {
        for (BigDecimal received : List.of(new BigDecimal("1.5"), BigDecimal.ONE.negate(), BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)))
            assertThrows(ResponseStatusException.class, () -> service.saveInvoice(request(PaymentMethod.efectivo, received), UUID.randomUUID()));
    }

    @Test
    void mapsUnsupportedTransactionsAndDuplicateOperationToBusinessErrors() {
        doThrow(new MongoCommandException(org.bson.BsonDocument.parse("{code:20,errmsg:'unsupported'}"), new ServerAddress()))
                .when(session).withTransaction(any(TransactionBody.class));
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
        doThrow(new MongoCommandException(org.bson.BsonDocument.parse("{code:11000,errmsg:'duplicate'}"), new ServerAddress()))
                .when(session).withTransaction(any(TransactionBody.class));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.saveInvoice(request(PaymentMethod.efectivo, null), UUID.randomUUID())).getStatusCode().value());
    }
}
