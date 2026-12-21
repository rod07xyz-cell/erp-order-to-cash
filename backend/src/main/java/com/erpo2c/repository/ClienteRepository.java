package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL del maestro de clientes y del cálculo de riesgo (exposición de crédito). */
@Repository
public class ClienteRepository {

    /** Fila del cliente leída con bloqueo, para decidir sobre su crédito sin carreras. */
    public record ClienteBloqueado(long id, boolean activo, BigDecimal limiteCredito, int diasPago) {
    }

    private final JdbcTemplate jdbc;

    public ClienteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertar(String nombre, String nif, int diasPago, BigDecimal limiteCredito) {
        return jdbc.queryForObject("""
                INSERT INTO cliente (nombre, nif, dias_pago, limite_credito)
                VALUES (?, ?, ?, ?)
                RETURNING id""", Long.class, nombre, nif, diasPago, limiteCredito);
    }

    public Optional<Long> buscarIdPorNif(String nif) {
        return jdbc.queryForList("SELECT id FROM cliente WHERE nif = ?", Long.class, nif)
                .stream().findFirst();
    }

    /**
     * SELECT ... FOR UPDATE: bloquea la fila del cliente hasta el final de la transacción.
     * Si llegan dos pedidos a la vez del mismo cliente, el segundo espera y ve el riesgo
     * ya actualizado por el primero.
     */
    public Optional<ClienteBloqueado> bloquear(long id) {
        return jdbc.query("""
                        SELECT id, activo, limite_credito, dias_pago
                          FROM cliente WHERE id = ? FOR UPDATE""",
                (rs, i) -> new ClienteBloqueado(rs.getLong("id"), rs.getBoolean("activo"),
                        rs.getBigDecimal("limite_credito"), rs.getInt("dias_pago")),
                id).stream().findFirst();
    }

    /**
     * Exposición de crédito, como en SAP (FD32): lo que el cliente nos debe ya
     * (facturas menos cobros) más lo que nos deberá por pedidos aún no facturados.
     */
    public BigDecimal exposicionCredito(long clienteId) {
        return jdbc.queryForObject("""
                SELECT round(
                  COALESCE((
                    SELECT sum(f.total - COALESCE((SELECT sum(c.importe) FROM cobro c
                                                    WHERE c.factura_id = f.id), 0))
                      FROM factura f
                      JOIN entrega e      ON e.id = f.entrega_id
                      JOIN pedido_venta p ON p.id = e.pedido_id
                     WHERE p.cliente_id = ?), 0)
                + COALESCE((
                    SELECT sum((lp.cantidad - COALESCE(fac.cantidad, 0))
                               * lp.precio * (1 + lp.iva_pct / 100))
                      FROM linea_pedido lp
                      JOIN pedido_venta p ON p.id = lp.pedido_id
                      LEFT JOIN (SELECT le.linea_pedido_id, sum(lf.cantidad) AS cantidad
                                   FROM linea_factura lf
                                   JOIN linea_entrega le ON le.id = lf.linea_entrega_id
                                  GROUP BY le.linea_pedido_id) fac
                             ON fac.linea_pedido_id = lp.id
                     WHERE p.cliente_id = ?), 0), 2)""",
                BigDecimal.class, clienteId, clienteId);
    }

    public Optional<Map<String, Object>> obtener(long id) {
        return jdbc.queryForList("""
                SELECT id, nombre, nif, dias_pago AS "diasPago",
                       limite_credito AS "limiteCredito", activo
                  FROM cliente WHERE id = ?""", id).stream().findFirst();
    }

    public List<Map<String, Object>> listar() {
        return jdbc.queryForList("""
                SELECT id, nombre, nif, dias_pago AS "diasPago",
                       limite_credito AS "limiteCredito", activo
                  FROM cliente ORDER BY id""");
    }
}
