package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL de la factura (VBRK / VBRP) y de los cobros (FI). */
@Repository
public class FacturaRepository {

    public record FacturaBloqueada(long id, long clienteId, long pedidoId, LocalDate fecha,
                                   BigDecimal total, BigDecimal cobrado) {
        public BigDecimal pendiente() {
            return total.subtract(cobrado);
        }
    }

    public record CobroBloqueado(long id, long facturaId, BigDecimal importe) {
    }

    private final JdbcTemplate jdbc;

    public FacturaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertar(long entregaId, LocalDate fecha, LocalDate vencimiento,
                         BigDecimal base, BigDecimal iva, BigDecimal total) {
        return jdbc.queryForObject("""
                INSERT INTO factura (entrega_id, fecha, vencimiento, base, iva, total)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id""",
                Long.class, entregaId, fecha, vencimiento, base, iva, total);
    }

    public void insertarLinea(long facturaId, long lineaEntregaId, BigDecimal cantidad,
                              BigDecimal precio, BigDecimal ivaPct, BigDecimal base) {
        jdbc.update("""
                INSERT INTO linea_factura (factura_id, linea_entrega_id, cantidad, precio, iva_pct, base)
                VALUES (?, ?, ?, ?, ?, ?)""", facturaId, lineaEntregaId, cantidad, precio, ivaPct, base);
    }

    public Optional<FacturaBloqueada> bloquear(long id) {
        return jdbc.query("""
                        SELECT f.id, p.cliente_id, p.id AS pedido_id, f.fecha, f.total,
                               COALESCE((SELECT sum(c.importe) FROM cobro c WHERE c.factura_id = f.id), 0)
                                 AS cobrado
                          FROM factura f
                          JOIN entrega e      ON e.id = f.entrega_id
                          JOIN pedido_venta p ON p.id = e.pedido_id
                         WHERE f.id = ?
                           FOR UPDATE OF f""",
                (rs, i) -> new FacturaBloqueada(rs.getLong("id"), rs.getLong("cliente_id"),
                        rs.getLong("pedido_id"), rs.getDate("fecha").toLocalDate(),
                        rs.getBigDecimal("total"), rs.getBigDecimal("cobrado")),
                id).stream().findFirst();
    }

    public void actualizarEstado(long facturaId, String estado) {
        jdbc.update("UPDATE factura SET estado = ? WHERE id = ?", estado, facturaId);
    }

    public long insertarCobro(long facturaId, LocalDate fecha, BigDecimal importe) {
        return jdbc.queryForObject("INSERT INTO cobro (factura_id, fecha, importe) VALUES (?, ?, ?) RETURNING id",
                Long.class, facturaId, fecha, importe);
    }

    public Optional<CobroBloqueado> bloquearCobro(long cobroId) {
        return jdbc.query("SELECT id, factura_id, importe FROM cobro WHERE id = ? FOR UPDATE",
                (rs, i) -> new CobroBloqueado(rs.getLong("id"), rs.getLong("factura_id"),
                        rs.getBigDecimal("importe")),
                cobroId).stream().findFirst();
    }

    public void cambiarFacturaDeCobro(long cobroId, long facturaId) {
        jdbc.update("UPDATE cobro SET factura_id = ? WHERE id = ?", facturaId, cobroId);
    }

    public Optional<Map<String, Object>> obtener(long id) {
        return jdbc.queryForList("""
                SELECT f.id, f.entrega_id AS "entregaId", e.pedido_id AS "pedidoId",
                       p.cliente_id AS "clienteId", f.fecha::text AS fecha,
                       f.vencimiento::text AS vencimiento, f.base, f.iva, f.total, f.estado,
                       COALESCE((SELECT sum(c.importe) FROM cobro c WHERE c.factura_id = f.id), 0)
                         AS cobrado,
                       (f.estado <> 'COBRADA' AND f.vencimiento < CURRENT_DATE) AS vencida
                  FROM factura f
                  JOIN entrega e      ON e.id = f.entrega_id
                  JOIN pedido_venta p ON p.id = e.pedido_id
                 WHERE f.id = ?""", id).stream().findFirst();
    }

    public List<Map<String, Object>> cobros(long facturaId) {
        return jdbc.queryForList("""
                SELECT id, fecha::text AS fecha, importe FROM cobro
                 WHERE factura_id = ? ORDER BY fecha, id""", facturaId);
    }
}
