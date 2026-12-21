package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL del pedido de venta (cabecera VBAK y posiciones VBAP). */
@Repository
public class PedidoRepository {

    public record PedidoBloqueado(long id, long clienteId, LocalDate fecha, String estado) {
    }

    /** Situación de una posición: pedido, entregado y lo que queda por entregar. */
    public record LineaPendiente(long id, BigDecimal cantidad, BigDecimal entregado) {
        public BigDecimal pendiente() {
            return cantidad.subtract(entregado);
        }
    }

    /** Cifras con las que se decide el estado del pedido. */
    public record Avance(BigDecimal pedido, BigDecimal entregado, int entregasSinFactura,
                         int facturas, int facturasCobradas) {
    }

    private final JdbcTemplate jdbc;

    public PedidoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertarCabecera(long clienteId, LocalDate fecha) {
        return jdbc.queryForObject(
                "INSERT INTO pedido_venta (cliente_id, fecha) VALUES (?, ?) RETURNING id",
                Long.class, clienteId, fecha);
    }

    public void insertarLinea(long pedidoId, int posicion, long materialId, BigDecimal cantidad,
                              BigDecimal precio, BigDecimal ivaPct) {
        jdbc.update("""
                INSERT INTO linea_pedido (pedido_id, posicion, material_id, cantidad, precio, iva_pct)
                VALUES (?, ?, ?, ?, ?, ?)""", pedidoId, posicion, materialId, cantidad, precio, ivaPct);
    }

    public Optional<PedidoBloqueado> bloquear(long id) {
        return jdbc.query("SELECT id, cliente_id, fecha, estado FROM pedido_venta WHERE id = ? FOR UPDATE",
                (rs, i) -> new PedidoBloqueado(rs.getLong("id"), rs.getLong("cliente_id"),
                        rs.getDate("fecha").toLocalDate(), rs.getString("estado")),
                id).stream().findFirst();
    }

    public List<LineaPendiente> lineasConPendiente(long pedidoId) {
        return jdbc.query("""
                        SELECT lp.id, lp.cantidad,
                               COALESCE((SELECT sum(le.cantidad) FROM linea_entrega le
                                          WHERE le.linea_pedido_id = lp.id), 0) AS entregado
                          FROM linea_pedido lp
                         WHERE lp.pedido_id = ?
                         ORDER BY lp.posicion""",
                (rs, i) -> new LineaPendiente(rs.getLong("id"), rs.getBigDecimal("cantidad"),
                        rs.getBigDecimal("entregado")),
                pedidoId);
    }

    public Avance avance(long pedidoId) {
        return jdbc.queryForObject("""
                WITH p AS (SELECT ?::bigint AS id)
                SELECT
                  (SELECT sum(cantidad) FROM linea_pedido, p WHERE pedido_id = p.id) AS pedido,
                  (SELECT COALESCE(sum(le.cantidad), 0) FROM linea_entrega le
                     JOIN entrega e ON e.id = le.entrega_id, p WHERE e.pedido_id = p.id) AS entregado,
                  (SELECT count(*) FROM entrega e, p
                    WHERE e.pedido_id = p.id
                      AND NOT EXISTS (SELECT 1 FROM factura f WHERE f.entrega_id = e.id)) AS sin_factura,
                  (SELECT count(*) FROM factura f JOIN entrega e ON e.id = f.entrega_id, p
                    WHERE e.pedido_id = p.id) AS facturas,
                  (SELECT count(*) FROM factura f JOIN entrega e ON e.id = f.entrega_id, p
                    WHERE e.pedido_id = p.id AND f.estado = 'COBRADA') AS cobradas""",
                (rs, i) -> new Avance(rs.getBigDecimal("pedido"), rs.getBigDecimal("entregado"),
                        rs.getInt("sin_factura"), rs.getInt("facturas"), rs.getInt("cobradas")),
                pedidoId);
    }

    public void actualizarEstado(long pedidoId, String estado) {
        jdbc.update("UPDATE pedido_venta SET estado = ? WHERE id = ?", estado, pedidoId);
    }

    public Optional<Map<String, Object>> cabecera(long id) {
        return jdbc.queryForList("""
                SELECT p.id, p.cliente_id AS "clienteId", c.nombre AS cliente,
                       p.fecha::text AS fecha, p.estado
                  FROM pedido_venta p JOIN cliente c ON c.id = p.cliente_id
                 WHERE p.id = ?""", id).stream().findFirst();
    }

    public List<Map<String, Object>> lineas(long pedidoId) {
        return jdbc.queryForList("""
                SELECT lp.id, lp.posicion, m.codigo AS material, m.descripcion,
                       lp.cantidad, lp.precio, lp.iva_pct AS "ivaPct",
                       COALESCE((SELECT sum(le.cantidad) FROM linea_entrega le
                                  WHERE le.linea_pedido_id = lp.id), 0) AS entregado
                  FROM linea_pedido lp JOIN material m ON m.id = lp.material_id
                 WHERE lp.pedido_id = ? ORDER BY lp.posicion""", pedidoId);
    }

    /** Usa la vista v_flujo_documentos (migración V3). */
    public List<Map<String, Object>> flujoDocumentos(long pedidoId) {
        return jdbc.queryForList("""
                SELECT tipo, documento_id AS "documentoId", fecha::text AS fecha, estado, importe
                  FROM v_flujo_documentos
                 WHERE pedido_id = ?
                 ORDER BY nivel, documento_id""", pedidoId);
    }
}
