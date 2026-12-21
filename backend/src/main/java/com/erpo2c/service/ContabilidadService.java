package com.erpo2c.service;

import com.erpo2c.repository.AsientoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Escribe los asientos contables que generan ventas (factura) y tesorería (cobro).
 * Es la "interrelación entre áreas": ventas no puede facturar sin que finanzas quede apuntado.
 */
@Service
public class ContabilidadService {

    public static final String CLIENTES = "430";
    public static final String IVA_REPERCUTIDO = "477";
    public static final String BANCOS = "572";
    public static final String VENTAS = "700";

    /** Una línea del asiento: una cuenta y su importe al debe o al haber. */
    public record Apunte(String cuenta, BigDecimal debe, BigDecimal haber) {
        public static Apunte debe(String cuenta, BigDecimal importe) {
            return new Apunte(cuenta, importe, BigDecimal.ZERO);
        }

        public static Apunte haber(String cuenta, BigDecimal importe) {
            return new Apunte(cuenta, BigDecimal.ZERO, importe);
        }
    }

    private final AsientoRepository asientos;

    public ContabilidadService(AsientoRepository asientos) {
        this.asientos = asientos;
    }

    /**
     * MANDATORY: solo se puede llamar desde dentro de una transacción ya abierta (la de la
     * factura o la del cobro). Si algo falla aquí, se deshace también el documento de origen:
     * nunca queda una factura sin su asiento ni un asiento sin su factura.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long registrar(LocalDate fecha, String descripcion, Long facturaId, Long cobroId,
                          List<Apunte> apuntes) {
        // Partida doble: un apunte a cero no tiene sentido contable (y la tabla lo prohíbe),
        // así que se omite. Caso típico: el IVA de un material exento (0 %). Ver incidencia INC-0002.
        List<Apunte> conImporte = apuntes.stream()
                .filter(a -> a.debe().signum() != 0 || a.haber().signum() != 0)
                .toList();

        BigDecimal debe = conImporte.stream().map(Apunte::debe).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal haber = conImporte.stream().map(Apunte::haber).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (debe.compareTo(haber) != 0 || debe.signum() == 0) {
            // Es un error de programación, no del usuario: se lanza y se deshace todo.
            throw new IllegalStateException("Asiento descuadrado: debe " + debe + " / haber " + haber);
        }

        long asientoId = asientos.insertarAsiento(fecha, descripcion, facturaId, cobroId);
        for (Apunte a : conImporte) {
            asientos.insertarApunte(asientoId, a.cuenta(), a.debe(), a.haber());
        }
        return asientoId;
    }
}
