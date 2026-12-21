package com.erpo2c.service;

import com.erpo2c.dto.Peticiones.NuevaFactura;
import com.erpo2c.dto.Peticiones.NuevoCobro;
import com.erpo2c.exception.NoEncontradoException;
import com.erpo2c.exception.ReglaNegocioException;
import com.erpo2c.repository.EntregaRepository;
import com.erpo2c.repository.EntregaRepository.EntregaBloqueada;
import com.erpo2c.repository.EntregaRepository.LineaFacturable;
import com.erpo2c.repository.FacturaRepository;
import com.erpo2c.repository.FacturaRepository.CobroBloqueado;
import com.erpo2c.repository.FacturaRepository.FacturaBloqueada;
import com.erpo2c.service.ContabilidadService.Apunte;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Facturación (regla 3), asiento de la factura (regla 4) y cobros (regla 5).
 * Cada método es UNA transacción: el documento, su asiento y los estados se guardan
 * juntos o no se guarda nada.
 */
@Service
public class FacturaService {

    private final EntregaRepository entregas;
    private final FacturaRepository facturas;
    private final ContabilidadService contabilidad;
    private final EstadoService estados;

    public FacturaService(EntregaRepository entregas, FacturaRepository facturas,
                          ContabilidadService contabilidad, EstadoService estados) {
        this.entregas = entregas;
        this.facturas = facturas;
        this.contabilidad = contabilidad;
        this.estados = estados;
    }

    /**
     * Regla 3 · Solo se factura una entrega no facturada; vencimiento = fecha + días de pago.
     * Regla 4 · En la misma transacción: 430 Clientes al debe por el total;
     *           700 Ventas (base) y 477 IVA repercutido (cuota) al haber.
     */
    @Transactional
    public Map<String, Object> facturarEntrega(long entregaId, NuevaFactura p) {
        EntregaBloqueada entrega = entregas.bloquear(entregaId)
                .orElseThrow(() -> new NoEncontradoException("Entrega", entregaId));
        if (entrega.facturaId() != null) {
            throw new ReglaNegocioException("ENTREGA_YA_FACTURADA",
                    "La entrega " + entregaId + " ya está facturada en la factura " + entrega.facturaId(),
                    Map.of("facturaId", entrega.facturaId()));
        }
        LocalDate fecha = p != null && p.fecha() != null ? p.fecha() : LocalDate.now();
        if (fecha.isBefore(entrega.fecha())) {
            throw new ReglaNegocioException("FECHA_INVALIDA",
                    "La factura no puede ser anterior a la entrega (" + entrega.fecha() + ")");
        }
        LocalDate vencimiento = fecha.plusDays(entrega.diasPago());

        List<LineaFacturable> lineas = entregas.lineasFacturables(entregaId);
        BigDecimal base = BigDecimal.ZERO;
        BigDecimal iva = BigDecimal.ZERO;
        for (LineaFacturable l : lineas) {
            BigDecimal b = Importes.base(l.cantidad(), l.precio());
            base = base.add(b);
            iva = iva.add(Importes.iva(b, l.ivaPct()));
        }
        BigDecimal total = base.add(iva);
        if (total.signum() == 0) {
            throw new ReglaNegocioException("FACTURA_IMPORTE_CERO", "La entrega " + entregaId + " no tiene importe");
        }

        long facturaId = facturas.insertar(entregaId, fecha, vencimiento, base, iva, total);
        for (LineaFacturable l : lineas) {
            BigDecimal b = Importes.base(l.cantidad(), l.precio());
            facturas.insertarLinea(facturaId, l.lineaEntregaId(), l.cantidad(), l.precio(), l.ivaPct(), b);
        }

        long asientoId = contabilidad.registrar(fecha, "Factura " + facturaId, facturaId, null, List.of(
                Apunte.debe(ContabilidadService.CLIENTES, total),
                Apunte.haber(ContabilidadService.VENTAS, base),
                Apunte.haber(ContabilidadService.IVA_REPERCUTIDO, iva)));

        String estadoPedido = estados.recalcularPedido(entrega.pedidoId());

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", facturaId);
        r.put("entregaId", entregaId);
        r.put("fecha", fecha.toString());
        r.put("vencimiento", vencimiento.toString());
        r.put("base", base);
        r.put("iva", iva);
        r.put("total", total);
        r.put("asientoId", asientoId);
        r.put("estadoPedido", estadoPedido);
        return r;
    }

    /**
     * Regla 5 · Cobro: 572 Bancos al debe y 430 Clientes al haber; nunca más que lo pendiente.
     * Actualiza el estado de la factura y del pedido.
     */
    @Transactional
    public Map<String, Object> cobrar(long facturaId, NuevoCobro p) {
        FacturaBloqueada factura = facturas.bloquear(facturaId)
                .orElseThrow(() -> new NoEncontradoException("Factura", facturaId));
        if (factura.pendiente().signum() == 0) {
            throw new ReglaNegocioException("FACTURA_YA_COBRADA", "La factura " + facturaId + " ya está cobrada");
        }
        if (p.importe().compareTo(factura.pendiente()) > 0) {
            throw new ReglaNegocioException("COBRO_EXCEDE_PENDIENTE",
                    "El cobro de " + p.importe() + " € supera lo pendiente de la factura (" + factura.pendiente() + " €)",
                    Map.of("facturaId", facturaId, "pendiente", factura.pendiente(), "importe", p.importe()));
        }
        LocalDate fecha = p.fecha() != null ? p.fecha() : LocalDate.now();
        if (fecha.isBefore(factura.fecha())) {
            throw new ReglaNegocioException("FECHA_INVALIDA",
                    "El cobro no puede ser anterior a la factura (" + factura.fecha() + ")");
        }
        BigDecimal importe = Importes.redondear(p.importe());

        long cobroId = facturas.insertarCobro(facturaId, fecha, importe);
        long asientoId = contabilidad.registrar(fecha, "Cobro " + cobroId + " de la factura " + facturaId,
                null, cobroId, List.of(
                        Apunte.debe(ContabilidadService.BANCOS, importe),
                        Apunte.haber(ContabilidadService.CLIENTES, importe)));

        String estadoFactura = estados.recalcularFactura(facturaId);
        String estadoPedido = estados.recalcularPedido(factura.pedidoId());

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", cobroId);
        r.put("facturaId", facturaId);
        r.put("fecha", fecha.toString());
        r.put("importe", importe);
        r.put("asientoId", asientoId);
        r.put("estadoFactura", estadoFactura);
        r.put("estadoPedido", estadoPedido);
        return r;
    }

    /**
     * Soporte N2 (incidencia INC-0003): el cobro se imputó a otra factura del mismo cliente.
     * Se mueve a la factura correcta. La 430 no cambia, porque el saldo es del cliente,
     * pero sí los estados de ambas facturas y de sus pedidos.
     */
    @Transactional
    public Map<String, Object> reimputarCobro(long cobroId, long facturaDestinoId) {
        CobroBloqueado cobro = facturas.bloquearCobro(cobroId)
                .orElseThrow(() -> new NoEncontradoException("Cobro", cobroId));
        if (cobro.facturaId() == facturaDestinoId) {
            throw new ReglaNegocioException("REIMPUTACION_MISMA_FACTURA",
                    "El cobro " + cobroId + " ya está en la factura " + facturaDestinoId);
        }
        // Se bloquean las dos facturas siempre en el mismo orden (id menor primero)
        // para que dos reimputaciones cruzadas no se queden esperándose (deadlock).
        long primera = Math.min(cobro.facturaId(), facturaDestinoId);
        long segunda = Math.max(cobro.facturaId(), facturaDestinoId);
        FacturaBloqueada f1 = facturas.bloquear(primera).orElseThrow(() -> new NoEncontradoException("Factura", primera));
        FacturaBloqueada f2 = facturas.bloquear(segunda).orElseThrow(() -> new NoEncontradoException("Factura", segunda));
        FacturaBloqueada origen = f1.id() == cobro.facturaId() ? f1 : f2;
        FacturaBloqueada destino = f1.id() == facturaDestinoId ? f1 : f2;

        if (origen.clienteId() != destino.clienteId()) {
            throw new ReglaNegocioException("REIMPUTACION_OTRO_CLIENTE",
                    "Solo se puede reimputar entre facturas del mismo cliente");
        }
        if (cobro.importe().compareTo(destino.pendiente()) > 0) {
            throw new ReglaNegocioException("COBRO_EXCEDE_PENDIENTE",
                    "La factura " + destino.id() + " solo tiene " + destino.pendiente() + " € pendientes",
                    Map.of("facturaId", destino.id(), "pendiente", destino.pendiente(), "importe", cobro.importe()));
        }

        facturas.cambiarFacturaDeCobro(cobroId, destino.id());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("cobroId", cobroId);
        r.put("facturaOrigen", Map.of("id", origen.id(), "estado", estados.recalcularFactura(origen.id())));
        r.put("facturaDestino", Map.of("id", destino.id(), "estado", estados.recalcularFactura(destino.id())));
        estados.recalcularPedido(origen.pedidoId());
        estados.recalcularPedido(destino.pedidoId());
        return r;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> consultar(long facturaId) {
        Map<String, Object> r = new LinkedHashMap<>(facturas.obtener(facturaId)
                .orElseThrow(() -> new NoEncontradoException("Factura", facturaId)));
        r.put("cobros", facturas.cobros(facturaId));
        return r;
    }
}
