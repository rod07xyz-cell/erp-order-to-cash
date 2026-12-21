package com.erpo2c.service;

import com.erpo2c.repository.FacturaRepository;
import com.erpo2c.repository.PedidoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


/**
 * Recalcula los estados a partir de los documentos que existen, en lugar de "empujarlos"
 * a mano en cada paso. Así el estado nunca puede contradecir a los datos.
 *
 * Pedido:  ABIERTO → ENTREGADO_PARCIAL → ENTREGADO → FACTURADO → COBRADO
 * Factura: PENDIENTE → COBRADA_PARCIAL → COBRADA
 * "Vencida" no es un estado: se calcula comparando el vencimiento con la fecha de hoy.
 */
@Service
public class EstadoService {

    private final PedidoRepository pedidos;
    private final FacturaRepository facturas;

    public EstadoService(PedidoRepository pedidos, FacturaRepository facturas) {
        this.pedidos = pedidos;
        this.facturas = facturas;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String recalcularPedido(long pedidoId) {
        PedidoRepository.Avance a = pedidos.avance(pedidoId);
        String estado;
        if (a.entregado().signum() == 0) {
            estado = "ABIERTO";
        } else if (a.entregado().compareTo(a.pedido()) < 0) {
            estado = "ENTREGADO_PARCIAL";
        } else if (a.entregasSinFactura() > 0) {
            estado = "ENTREGADO";
        } else if (a.facturasCobradas() < a.facturas()) {
            estado = "FACTURADO";
        } else {
            estado = "COBRADO";
        }
        pedidos.actualizarEstado(pedidoId, estado);
        return estado;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String recalcularFactura(long facturaId) {
        FacturaRepository.FacturaBloqueada f = facturas.bloquear(facturaId).orElseThrow();
        String estado;
        if (f.cobrado().signum() == 0) {
            estado = "PENDIENTE";
        } else if (f.cobrado().compareTo(f.total()) < 0) {
            estado = "COBRADA_PARCIAL";
        } else {
            estado = "COBRADA";
        }
        facturas.actualizarEstado(facturaId, estado);
        return estado;
    }
}
