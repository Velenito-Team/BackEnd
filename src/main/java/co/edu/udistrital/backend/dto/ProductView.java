package co.edu.udistrital.backend.dto;

import co.edu.udistrital.backend.model.Unit;
import java.math.BigDecimal;
import java.time.Instant;

/** Catalog response, independent of the persistence entity. */
public record ProductView(String id, String nombre, String nombreNormalizado, String categoria,
        String categoriaNormalizada, BigDecimal precioCompra, BigDecimal precioVenta, Unit unidad,
        boolean fraccionable, BigDecimal stock, BigDecimal umbralMinimo, boolean activo,
        Instant creadoEn, Instant actualizadoEn) { }
