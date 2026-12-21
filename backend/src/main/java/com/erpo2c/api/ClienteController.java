package com.erpo2c.api;

import com.erpo2c.dto.Peticiones.NuevoCliente;
import com.erpo2c.repository.MaterialRepository;
import com.erpo2c.service.ClienteService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Datos maestros: clientes y materiales. */
@RestController
public class ClienteController {

    private final ClienteService clientes;
    private final MaterialRepository materiales;

    public ClienteController(ClienteService clientes, MaterialRepository materiales) {
        this.clientes = clientes;
        this.materiales = materiales;
    }

    @PostMapping("/clientes")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> alta(@Valid @RequestBody NuevoCliente peticion) {
        return clientes.ficha(clientes.alta(peticion));
    }

    @GetMapping("/clientes/{id}")
    public Map<String, Object> ficha(@PathVariable long id) {
        return clientes.ficha(id);
    }

    /** GET /clientes → todos; GET /clientes?nif=B12345678 → ese cliente (o lista vacía). */
    @GetMapping("/clientes")
    public List<Map<String, Object>> buscar(@RequestParam(required = false) String nif) {
        return clientes.buscar(nif);
    }

    @GetMapping("/materiales")
    public List<Map<String, Object>> materiales() {
        return materiales.listar();
    }
}
