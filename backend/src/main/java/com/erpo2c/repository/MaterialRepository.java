package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL del maestro de materiales. */
@Repository
public class MaterialRepository {

    /** Lo que el pedido necesita copiar del maestro en el momento de crearse. */
    public record DatosPrecio(long id, BigDecimal precio, BigDecimal ivaPct, boolean activo) {
    }

    private final JdbcTemplate jdbc;

    public MaterialRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<DatosPrecio> datosPrecio(long id) {
        return jdbc.query("SELECT id, precio, iva_pct, activo FROM material WHERE id = ?",
                (rs, i) -> new DatosPrecio(rs.getLong("id"), rs.getBigDecimal("precio"),
                        rs.getBigDecimal("iva_pct"), rs.getBoolean("activo")),
                id).stream().findFirst();
    }

    public List<Map<String, Object>> listar() {
        return jdbc.queryForList("""
                SELECT id, codigo, descripcion, unidad, precio, iva_pct AS "ivaPct", activo
                  FROM material ORDER BY codigo""");
    }
}
