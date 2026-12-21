package com.erpo2c.api;

import com.erpo2c.dto.Peticiones.NuevaEntrega;
import com.erpo2c.dto.Peticiones.NuevaFactura;
import com.erpo2c.dto.Peticiones.NuevoCobro;
import com.erpo2c.dto.Peticiones.NuevoPedido;
import com.erpo2c.dto.Peticiones.Reimputacion;
import com.erpo2c.service.FacturaService;
import com.erpo2c.service.PedidoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * El proceso Order-to-Cash, en el orden en que ocurre:
 * pedido → entrega → factura → cobro. El controlador solo traduce HTTP:
 * las reglas viven en los servicios.
 */
@RestController
public class VentasController {

    private final PedidoService pedidos;
    private final FacturaService facturas;

    public VentasController(PedidoService pedidos, FacturaService facturas) {
        this.pedidos = pedidos;
        this.facturas = facturas;
    }

    @PostMapping("/pedidos")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> crearPedido(@Valid @RequestBody NuevoPedido peticion) {
        return pedidos.crear(peticion);
    }

    @GetMapping("/pedidos/{id}")
    public Map<String, Object> consultarPedido(@PathVariable long id) {
        return pedidos.consultar(id);
    }

    @PostMapping("/pedidos/{id}/entregas")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> entregar(@PathVariable long id,
                                        @Valid @RequestBody(required = false) NuevaEntrega peticion) {
        return pedidos.entregar(id, peticion);
    }

    @PostMapping("/entregas/{id}/factura")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> facturar(@PathVariable long id,
                                        @RequestBody(required = false) NuevaFactura peticion) {
        return facturas.facturarEntrega(id, peticion);
    }

    @GetMapping("/facturas/{id}")
    public Map<String, Object> consultarFactura(@PathVariable long id) {
        return facturas.consultar(id);
    }

    @PostMapping("/facturas/{id}/cobros")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> cobrar(@PathVariable long id, @Valid @RequestBody NuevoCobro peticion) {
        return facturas.cobrar(id, peticion);
    }

    @PostMapping("/cobros/{id}/reimputacion")
    public Map<String, Object> reimputar(@PathVariable long id, @Valid @RequestBody Reimputacion peticion) {
        return facturas.reimputarCobro(id, peticion.facturaId());
    }
}
