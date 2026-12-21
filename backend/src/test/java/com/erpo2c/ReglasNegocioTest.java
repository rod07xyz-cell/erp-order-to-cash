package com.erpo2c;

import com.erpo2c.dto.Peticiones.NuevaEntrega;
import com.erpo2c.dto.Peticiones.NuevaFactura;
import com.erpo2c.dto.Peticiones.NuevaLineaEntrega;
import com.erpo2c.dto.Peticiones.NuevaLineaPedido;
import com.erpo2c.dto.Peticiones.NuevoCliente;
import com.erpo2c.dto.Peticiones.NuevoCobro;
import com.erpo2c.dto.Peticiones.NuevoPedido;
import com.erpo2c.exception.ReglaNegocioException;
import com.erpo2c.service.ClienteService;
import com.erpo2c.service.FacturaService;
import com.erpo2c.service.PedidoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Un test por regla de negocio, contra PostgreSQL real (base erp_test).
 * @Transactional en la clase: cada test se deshace al terminar, así no se ensucian entre sí.
 */
@SpringBootTest
@Transactional
class ReglasNegocioTest {

    private static final LocalDate HOY = LocalDate.of(2026, 3, 2);

    @Autowired ClienteService clientes;
    @Autowired PedidoService pedidos;
    @Autowired FacturaService facturas;
    @Autowired JdbcTemplate jdbc;

    // ---------- utilidades ----------

    private long cliente(String limite, int diasPago) {
        String nif = "T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return clientes.alta(new NuevoCliente("Cliente de prueba", nif, diasPago, new BigDecimal(limite)));
    }

    private long material(String codigo) {
        return jdbc.queryForObject("SELECT id FROM material WHERE codigo = ?", Long.class, codigo);
    }

    /** MAT-003 = monitor de 139,00 € + 21 % IVA = 168,19 € por unidad. */
    private Map<String, Object> pedidoMonitores(long clienteId, int unidades) {
        return pedidos.crear(new NuevoPedido(clienteId, HOY,
                List.of(new NuevaLineaPedido(material("MAT-003"), BigDecimal.valueOf(unidades)))));
    }

    private long id(Map<String, Object> r) {
        return ((Number) r.get("id")).longValue();
    }

    private long primeraLinea(long pedidoId) {
        return jdbc.queryForObject("SELECT id FROM linea_pedido WHERE pedido_id = ? ORDER BY posicion LIMIT 1",
                Long.class, pedidoId);
    }

    private BigDecimal suma(String columna, long asientoId) {
        return jdbc.queryForObject("SELECT sum(" + columna + ") FROM apunte WHERE asiento_id = ?",
                BigDecimal.class, asientoId);
    }

    private String codigoDeError(Runnable accion) {
        try {
            accion.run();
        } catch (ReglaNegocioException e) {
            return e.getCodigo();
        }
        throw new AssertionError("Se esperaba una ReglaNegocioException");
    }

    // ---------- regla 1 ----------

    @Test
    @DisplayName("Regla 1: un pedido que supera el crédito disponible se bloquea")
    void bloqueoPorCredito() {
        long c = cliente("1000.00", 30);
        pedidoMonitores(c, 5); // 5 × 168,19 = 840,95 € → cabe en 1.000 €

        assertThatThrownBy(() -> pedidoMonitores(c, 2)) // +336,38 € → 1.177,33 € > 1.000 €
                .isInstanceOf(ReglaNegocioException.class)
                .extracting("codigo").isEqualTo("CREDITO_EXCEDIDO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pedido_venta WHERE cliente_id = ?", Integer.class, c))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Regla 1: al cobrar, el crédito se libera y el cliente puede volver a pedir")
    void elCobroLiberaCredito() {
        long c = cliente("1000.00", 30);
        long pedido = id(pedidoMonitores(c, 5));
        long entrega = id(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)));
        Map<String, Object> factura = facturas.facturarEntrega(entrega, new NuevaFactura(HOY));
        facturas.cobrar(id(factura), new NuevoCobro(HOY, (BigDecimal) factura.get("total")));

        assertThat(pedidoMonitores(c, 5).get("estado")).isEqualTo("ABIERTO");
    }

    // ---------- regla 2 ----------

    @Test
    @DisplayName("Regla 2: no se entrega más de lo pendiente; las parciales se acumulan")
    void entregaNoSuperaPendiente() {
        long c = cliente("50000.00", 30);
        long pedido = id(pedidoMonitores(c, 10));
        long linea = primeraLinea(pedido);

        Map<String, Object> parcial = pedidos.entregar(pedido,
                new NuevaEntrega(HOY, List.of(new NuevaLineaEntrega(linea, BigDecimal.valueOf(6)))));
        assertThat(parcial.get("estadoPedido")).isEqualTo("ENTREGADO_PARCIAL");

        assertThat(codigoDeError(() -> pedidos.entregar(pedido,
                new NuevaEntrega(HOY, List.of(new NuevaLineaEntrega(linea, BigDecimal.valueOf(5)))))))
                .isEqualTo("CANTIDAD_EXCEDE_PENDIENTE");

        assertThat(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)).get("estadoPedido"))
                .isEqualTo("ENTREGADO");
        assertThat(codigoDeError(() -> pedidos.entregar(pedido, new NuevaEntrega(HOY, null))))
                .isEqualTo("PEDIDO_SIN_PENDIENTE");
    }

    // ---------- regla 3 ----------

    @Test
    @DisplayName("Regla 3: una entrega se factura una sola vez y vence a los días de pago del cliente")
    void facturaUnicaYVencimiento() {
        long c = cliente("50000.00", 45);
        long pedido = id(pedidoMonitores(c, 2));
        long entrega = id(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)));

        Map<String, Object> f = facturas.facturarEntrega(entrega, new NuevaFactura(HOY));
        assertThat(f.get("vencimiento")).isEqualTo(HOY.plusDays(45).toString());
        assertThat(f.get("total")).isEqualTo(new BigDecimal("336.38"));
        assertThat(f.get("estadoPedido")).isEqualTo("FACTURADO");

        assertThat(codigoDeError(() -> facturas.facturarEntrega(entrega, new NuevaFactura(HOY))))
                .isEqualTo("ENTREGA_YA_FACTURADA");
    }

    // ---------- regla 4 ----------

    @Test
    @DisplayName("Regla 4: la factura genera 430 al debe contra 700 y 477 al haber, cuadrado")
    void asientoDeFactura() {
        long c = cliente("50000.00", 30);
        long pedido = id(pedidoMonitores(c, 3)); // base 417,00 · IVA 87,57 · total 504,57
        long entrega = id(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)));
        long asiento = ((Number) facturas.facturarEntrega(entrega, new NuevaFactura(HOY)).get("asientoId")).longValue();

        List<Map<String, Object>> apuntes = jdbc.queryForList(
                "SELECT cuenta_codigo, debe, haber FROM apunte WHERE asiento_id = ? ORDER BY cuenta_codigo", asiento);
        assertThat(apuntes).extracting(a -> a.get("cuenta_codigo")).containsExactly("430", "477", "700");
        assertThat(apuntes.get(0).get("debe")).isEqualTo(new BigDecimal("504.57"));
        assertThat(apuntes.get(1).get("haber")).isEqualTo(new BigDecimal("87.57"));
        assertThat(apuntes.get(2).get("haber")).isEqualTo(new BigDecimal("417.00"));
        assertThat(suma("debe", asiento)).isEqualByComparingTo(suma("haber", asiento));
    }

    @Test
    @DisplayName("Regla 4 (INC-0002): un material exento de IVA factura sin apunte de 477")
    void facturaExentaDeIva() {
        long c = cliente("50000.00", 30);
        long pedido = id(pedidos.crear(new NuevoPedido(c, HOY,
                List.of(new NuevaLineaPedido(material("MAT-025"), BigDecimal.ONE)))));
        long entrega = id(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)));
        Map<String, Object> f = facturas.facturarEntrega(entrega, new NuevaFactura(HOY));

        long asiento = ((Number) f.get("asientoId")).longValue();
        assertThat(jdbc.queryForList("SELECT cuenta_codigo FROM apunte WHERE asiento_id = ? ORDER BY 1",
                String.class, asiento)).containsExactly("430", "700");
        assertThat(suma("debe", asiento)).isEqualByComparingTo("180.00");
    }

    // ---------- regla 5 ----------

    @Test
    @DisplayName("Regla 5: el cobro genera 572 contra 430, no supera lo pendiente y actualiza estados")
    void cobro() {
        long c = cliente("50000.00", 30);
        long pedido = id(pedidoMonitores(c, 1)); // 168,19 €
        long entrega = id(pedidos.entregar(pedido, new NuevaEntrega(HOY, null)));
        long factura = id(facturas.facturarEntrega(entrega, new NuevaFactura(HOY)));

        Map<String, Object> parcial = facturas.cobrar(factura, new NuevoCobro(HOY.plusDays(10), new BigDecimal("100.00")));
        assertThat(parcial.get("estadoFactura")).isEqualTo("COBRADA_PARCIAL");

        assertThat(codigoDeError(() -> facturas.cobrar(factura, new NuevoCobro(HOY.plusDays(20), new BigDecimal("70.00")))))
                .isEqualTo("COBRO_EXCEDE_PENDIENTE");

        Map<String, Object> resto = facturas.cobrar(factura, new NuevoCobro(HOY.plusDays(20), new BigDecimal("68.19")));
        assertThat(resto.get("estadoFactura")).isEqualTo("COBRADA");
        assertThat(resto.get("estadoPedido")).isEqualTo("COBRADO");

        long asiento = ((Number) resto.get("asientoId")).longValue();
        assertThat(jdbc.queryForList("SELECT cuenta_codigo FROM apunte WHERE asiento_id = ? AND debe > 0",
                String.class, asiento)).containsExactly("572");
        assertThat(suma("haber", asiento)).isEqualByComparingTo("68.19");
    }

    // ---------- soporte ----------

    @Test
    @DisplayName("Soporte (INC-0003): un cobro mal imputado se mueve a la factura correcta")
    void reimputacionDeCobro() {
        long c = cliente("50000.00", 30);
        long fA = id(facturas.facturarEntrega(id(pedidos.entregar(id(pedidoMonitores(c, 1)),
                new NuevaEntrega(HOY, null))), new NuevaFactura(HOY)));
        long fB = id(facturas.facturarEntrega(id(pedidos.entregar(id(pedidoMonitores(c, 1)),
                new NuevaEntrega(HOY, null))), new NuevaFactura(HOY)));

        long cobro = id(facturas.cobrar(fB, new NuevoCobro(HOY, new BigDecimal("168.19")))); // debía ir a A
        facturas.reimputarCobro(cobro, fA);

        assertThat(jdbc.queryForObject("SELECT estado FROM factura WHERE id = ?", String.class, fA)).isEqualTo("COBRADA");
        assertThat(jdbc.queryForObject("SELECT estado FROM factura WHERE id = ?", String.class, fB)).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("Integridad: todos los asientos de la base cuadran")
    void todosLosAsientosCuadran() {
        long c = cliente("50000.00", 30);
        long entrega = id(pedidos.entregar(id(pedidoMonitores(c, 7)), new NuevaEntrega(HOY, null)));
        long factura = id(facturas.facturarEntrega(entrega, new NuevaFactura(HOY)));
        facturas.cobrar(factura, new NuevoCobro(HOY, new BigDecimal("500.00")));

        Integer descuadrados = jdbc.queryForObject("""
                SELECT count(*) FROM (SELECT asiento_id FROM apunte GROUP BY asiento_id
                                      HAVING sum(debe) <> sum(haber)) d""", Integer.class);
        assertThat(descuadrados).isZero();
    }
}
