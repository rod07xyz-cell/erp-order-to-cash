package com.erpo2c.service;

import com.erpo2c.dto.Peticiones.NuevoCliente;
import com.erpo2c.exception.NoEncontradoException;
import com.erpo2c.exception.ReglaNegocioException;
import com.erpo2c.repository.ClienteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ClienteService {

    private final ClienteRepository clientes;

    public ClienteService(ClienteRepository clientes) {
        this.clientes = clientes;
    }

    /** Alta de cliente. El NIF es único: si ya existe, se devuelve 409 con el id existente. */
    @Transactional
    public long alta(NuevoCliente p) {
        String nif = p.nif().trim().toUpperCase();
        clientes.buscarIdPorNif(nif).ifPresent(id -> {
            throw new ReglaNegocioException("CLIENTE_DUPLICADO",
                    "Ya existe un cliente con el NIF " + nif, Map.of("clienteId", id), 409);
        });
        return clientes.insertar(p.nombre().trim(), nif, p.diasPago(), p.limiteCredito());
    }

    /** Ficha del cliente con su riesgo actual y el crédito que le queda disponible. */
    @Transactional(readOnly = true)
    public Map<String, Object> ficha(long id) {
        Map<String, Object> ficha = new HashMap<>(clientes.obtener(id)
                .orElseThrow(() -> new NoEncontradoException("Cliente", id)));
        BigDecimal exposicion = clientes.exposicionCredito(id);
        BigDecimal limite = (BigDecimal) ficha.get("limiteCredito");
        ficha.put("exposicionCredito", exposicion);
        ficha.put("creditoDisponible", limite.subtract(exposicion));
        return ficha;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> buscar(String nif) {
        if (nif == null || nif.isBlank()) {
            return clientes.listar();
        }
        return clientes.buscarIdPorNif(nif.trim().toUpperCase())
                .flatMap(clientes::obtener)
                .map(List::of)
                .orElse(List.of());
    }
}
