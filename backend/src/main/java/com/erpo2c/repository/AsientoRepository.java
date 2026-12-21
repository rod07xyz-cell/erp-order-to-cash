package com.erpo2c.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/** SQL de la contabilidad: cabecera del asiento (BKPF) y apuntes (BSEG). */
@Repository
public class AsientoRepository {

    private final JdbcTemplate jdbc;

    public AsientoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertarAsiento(LocalDate fecha, String descripcion, Long facturaId, Long cobroId) {
        return jdbc.queryForObject("""
                INSERT INTO asiento (fecha, descripcion, factura_id, cobro_id)
                VALUES (?, ?, ?, ?) RETURNING id""", Long.class, fecha, descripcion, facturaId, cobroId);
    }

    public void insertarApunte(long asientoId, String cuenta, BigDecimal debe, BigDecimal haber) {
        jdbc.update("INSERT INTO apunte (asiento_id, cuenta_codigo, debe, haber) VALUES (?, ?, ?, ?)",
                asientoId, cuenta, debe, haber);
    }
}
