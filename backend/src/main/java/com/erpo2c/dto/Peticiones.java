package com.erpo2c.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Cuerpos JSON que recibe la API. Son "records": clases inmutables que Java genera solas.
 * Las anotaciones las comprueba Spring antes de llegar al servicio (si fallan → HTTP 400).
 * Todas las fechas son opcionales: si no se mandan, se usa la de hoy. Así el script de
 * Python puede simular un año entero mandando fechas pasadas.
 */
public final class Peticiones {

    private Peticiones() {
    }

    public record NuevoCliente(
            @NotBlank @Size(max = 150) String nombre,
            @NotBlank @Size(max = 15) String nif,
            @NotNull @PositiveOrZero @Max(180) Integer diasPago,
            @NotNull @PositiveOrZero BigDecimal limiteCredito) {
    }

    public record NuevaLineaPedido(
            @NotNull Long materialId,
            @NotNull @Positive BigDecimal cantidad) {
    }

    public record NuevoPedido(
            @NotNull Long clienteId,
            LocalDate fecha,
            @NotEmpty List<@Valid NuevaLineaPedido> lineas) {
    }

    public record NuevaLineaEntrega(
            @NotNull Long lineaPedidoId,
            @NotNull @Positive BigDecimal cantidad) {
    }

    /** Sin líneas = se entrega todo lo pendiente del pedido. */
    public record NuevaEntrega(
            LocalDate fecha,
            List<@Valid NuevaLineaEntrega> lineas) {
    }

    public record NuevaFactura(LocalDate fecha) {
    }

    public record NuevoCobro(
            LocalDate fecha,
            @NotNull @Positive BigDecimal importe) {
    }

    /** Soporte N2: mover un cobro mal imputado a la factura correcta. */
    public record Reimputacion(@NotNull Long facturaId) {
    }
}
