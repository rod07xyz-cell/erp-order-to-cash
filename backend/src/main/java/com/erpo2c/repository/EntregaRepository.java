package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** SQL de la entrega de salida (LIKP / LIPS). */
@Repository
public class EntregaRepository {

    public record EntregaBloqueada(long id, long pedidoId, LocalDate fecha, Long facturaId, int diasPago) {
    }

    /** Lo que se factura de cada línea: cantidad entregada y precio/IVA copiados del pedido. */
    public record LineaFacturable(long lineaEntregaId, BigDecimal cantidad, BigDecimal precio, BigDecimal ivaPct) {
    }

    private final JdbcTemplate jdbc;

    public EntregaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertar(long pedidoId, LocalDate fecha) {
        return jdbc.queryForObject("INSERT INTO entrega (pedido_id, fecha) VALUES (?, ?) RETURNING id",
                Long.class, pedidoId, fecha);
    }

    public void insertarLinea(long entregaId, long lineaPedidoId, BigDecimal cantidad) {
        jdbc.update("INSERT INTO linea_entrega (entrega_id, linea_pedido_id, cantidad) VALUES (?, ?, ?)",
                entregaId, lineaPedidoId, cantidad);
    }

    /** Bloquea la entrega y trae lo necesario para facturarla (incluye los días de pago del cliente). */
    public Optional<EntregaBloqueada> bloquear(long id) {
        return jdbc.query("""
                        SELECT e.id, e.pedido_id, e.fecha, c.dias_pago,
                               (SELECT f.id FROM factura f WHERE f.entrega_id = e.id) AS factura_id
                          FROM entrega e
                          JOIN pedido_venta p ON p.id = e.pedido_id
                          JOIN cliente c      ON c.id = p.cliente_id
                         WHERE e.id = ?
                           FOR UPDATE OF e""",
                (rs, i) -> new EntregaBloqueada(rs.getLong("id"), rs.getLong("pedido_id"),
                        rs.getDate("fecha").toLocalDate(), (Long) rs.getObject("factura_id", Long.class),
                        rs.getInt("dias_pago")),
                id).stream().findFirst();
    }

    public List<LineaFacturable> lineasFacturables(long entregaId) {
        return jdbc.query("""
                        SELECT le.id, le.cantidad, lp.precio, lp.iva_pct
                          FROM linea_entrega le
                          JOIN linea_pedido lp ON lp.id = le.linea_pedido_id
                         WHERE le.entrega_id = ?
                         ORDER BY le.id""",
                (rs, i) -> new LineaFacturable(rs.getLong("id"), rs.getBigDecimal("cantidad"),
                        rs.getBigDecimal("precio"), rs.getBigDecimal("iva_pct")),
                entregaId);
    }
}
