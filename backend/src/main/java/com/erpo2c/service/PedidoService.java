package com.erpo2c.service;

import com.erpo2c.dto.Peticiones.NuevaEntrega;
import com.erpo2c.dto.Peticiones.NuevaLineaEntrega;
import com.erpo2c.dto.Peticiones.NuevaLineaPedido;
import com.erpo2c.dto.Peticiones.NuevoPedido;
import com.erpo2c.exception.NoEncontradoException;
import com.erpo2c.exception.ReglaNegocioException;
import com.erpo2c.repository.ClienteRepository;
import com.erpo2c.repository.ClienteRepository.ClienteBloqueado;
import com.erpo2c.repository.EntregaRepository;
import com.erpo2c.repository.MaterialRepository;
import com.erpo2c.repository.MaterialRepository.DatosPrecio;
import com.erpo2c.repository.PedidoRepository;
import com.erpo2c.repository.PedidoRepository.LineaPendiente;
import com.erpo2c.repository.PedidoRepository.PedidoBloqueado;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Ventas: pedido (regla 1, bloqueo por crédito) y entrega (regla 2, nunca más de lo pendiente). */
@Service
public class PedidoService {

    private final ClienteRepository clientes;
    private final MaterialRepository materiales;
    private final PedidoRepository pedidos;
    private final EntregaRepository entregas;
    private final EstadoService estados;

    public PedidoService(ClienteRepository clientes, MaterialRepository materiales, PedidoRepository pedidos,
                         EntregaRepository entregas, EstadoService estados) {
        this.clientes = clientes;
        this.materiales = materiales;
        this.pedidos = pedidos;
        this.entregas = entregas;
        this.estados = estados;
    }

    /**
     * Crea el pedido con sus posiciones (10, 20, 30... como en SAP).
     * Regla 1 · Bloqueo por crédito: si lo que el cliente ya debe más lo que tiene pedido y sin
     * facturar, más este pedido, supera su límite, el pedido se rechaza.
     */
    @Transactional
    public Map<String, Object> crear(NuevoPedido p) {
        ClienteBloqueado cliente = clientes.bloquear(p.clienteId())
                .orElseThrow(() -> new NoEncontradoException("Cliente", p.clienteId()));
        if (!cliente.activo()) {
            throw new ReglaNegocioException("CLIENTE_BLOQUEADO",
                    "El cliente " + cliente.id() + " está bloqueado y no admite pedidos nuevos");
        }
        LocalDate fecha = p.fecha() != null ? p.fecha() : LocalDate.now();

        // El precio y el IVA se COPIAN del maestro ahora: si mañana cambia el precio,
        // este pedido no cambia.
        List<DatosPrecio> precios = new ArrayList<>();
        BigDecimal importe = BigDecimal.ZERO;
        for (NuevaLineaPedido linea : p.lineas()) {
            DatosPrecio m = materiales.datosPrecio(linea.materialId())
                    .orElseThrow(() -> new NoEncontradoException("Material", linea.materialId()));
            if (!m.activo()) {
                throw new ReglaNegocioException("MATERIAL_INACTIVO",
                        "El material " + m.id() + " está dado de baja");
            }
            precios.add(m);
            BigDecimal base = Importes.base(linea.cantidad(), m.precio());
            importe = importe.add(base).add(Importes.iva(base, m.ivaPct()));
        }

        BigDecimal exposicion = clientes.exposicionCredito(cliente.id());
        BigDecimal disponible = cliente.limiteCredito().subtract(exposicion);
        if (importe.compareTo(disponible) > 0) {
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("clienteId", cliente.id());
            detalle.put("limiteCredito", cliente.limiteCredito());
            detalle.put("exposicionActual", exposicion);
            detalle.put("creditoDisponible", disponible);
            detalle.put("importePedido", importe);
            throw new ReglaNegocioException("CREDITO_EXCEDIDO",
                    "Pedido bloqueado por crédito: el cliente tiene " + disponible
                            + " € disponibles y el pedido suma " + importe + " €", detalle);
        }

        long pedidoId = pedidos.insertarCabecera(cliente.id(), fecha);
        for (int i = 0; i < p.lineas().size(); i++) {
            NuevaLineaPedido linea = p.lineas().get(i);
            DatosPrecio m = precios.get(i);
            pedidos.insertarLinea(pedidoId, (i + 1) * 10, m.id(), linea.cantidad(), m.precio(), m.ivaPct());
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", pedidoId);
        r.put("estado", "ABIERTO");
        r.put("importe", importe);
        r.put("lineas", pedidos.lineas(pedidoId));
        return r;
    }

    /**
     * Regla 2 · Entrega: nunca más cantidad de la pendiente en cada posición.
     * Sin líneas en la petición, se entrega todo lo pendiente.
     */
    @Transactional
    public Map<String, Object> entregar(long pedidoId, NuevaEntrega p) {
        PedidoBloqueado pedido = pedidos.bloquear(pedidoId)
                .orElseThrow(() -> new NoEncontradoException("Pedido", pedidoId));
        LocalDate fecha = p != null && p.fecha() != null ? p.fecha() : LocalDate.now();
        if (fecha.isBefore(pedido.fecha())) {
            throw new ReglaNegocioException("FECHA_INVALIDA",
                    "La entrega no puede ser anterior al pedido (" + pedido.fecha() + ")");
        }

        Map<Long, LineaPendiente> pendientes = pedidos.lineasConPendiente(pedidoId).stream()
                .collect(Collectors.toMap(LineaPendiente::id, Function.identity(),
                        (a, b) -> a, LinkedHashMap::new));

        List<NuevaLineaEntrega> aEntregar;
        if (p == null || p.lineas() == null || p.lineas().isEmpty()) {
            aEntregar = pendientes.values().stream()
                    .filter(l -> l.pendiente().signum() > 0)
                    .map(l -> new NuevaLineaEntrega(l.id(), l.pendiente()))
                    .toList();
        } else {
            aEntregar = p.lineas();
        }
        if (aEntregar.isEmpty()) {
            throw new ReglaNegocioException("PEDIDO_SIN_PENDIENTE",
                    "El pedido " + pedidoId + " ya está entregado por completo");
        }

        for (NuevaLineaEntrega l : aEntregar) {
            LineaPendiente lp = pendientes.get(l.lineaPedidoId());
            if (lp == null) {
                throw new ReglaNegocioException("LINEA_NO_PERTENECE",
                        "La línea " + l.lineaPedidoId() + " no pertenece al pedido " + pedidoId);
            }
            if (l.cantidad().compareTo(lp.pendiente()) > 0) {
                throw new ReglaNegocioException("CANTIDAD_EXCEDE_PENDIENTE",
                        "Se intentan entregar " + l.cantidad() + " y solo quedan " + lp.pendiente()
                                + " pendientes en la línea " + lp.id(),
                        Map.of("lineaPedidoId", lp.id(), "pendiente", lp.pendiente(),
                                "solicitado", l.cantidad()));
            }
        }

        long entregaId = entregas.insertar(pedidoId, fecha);
        for (NuevaLineaEntrega l : aEntregar) {
            entregas.insertarLinea(entregaId, l.lineaPedidoId(), l.cantidad());
        }
        String estado = estados.recalcularPedido(pedidoId);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", entregaId);
        r.put("pedidoId", pedidoId);
        r.put("fecha", fecha.toString());
        r.put("estadoPedido", estado);
        return r;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> consultar(long pedidoId) {
        Map<String, Object> r = new LinkedHashMap<>(pedidos.cabecera(pedidoId)
                .orElseThrow(() -> new NoEncontradoException("Pedido", pedidoId)));
        r.put("lineas", pedidos.lineas(pedidoId));
        r.put("flujoDocumentos", pedidos.flujoDocumentos(pedidoId));
        return r;
    }
}
