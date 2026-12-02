package co.edu.udistrital.backend.dto;

import co.edu.udistrital.backend.model.Unit;
import java.math.BigDecimal;

/** Writable catalog fields; identifiers, normalization and timestamps belong to the server. */
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
public record ProductRequest(String nombre, String categoria, BigDecimal precioCompra,
        BigDecimal precioVenta, Unit unidad, Boolean fraccionable, BigDecimal stock,
        BigDecimal umbralMinimo, Boolean activo) { }
