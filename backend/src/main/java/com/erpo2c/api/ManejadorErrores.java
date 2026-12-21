package com.erpo2c.api;

import com.erpo2c.exception.NoEncontradoException;
import com.erpo2c.exception.ReglaNegocioException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Convierte cualquier error en un JSON con el mismo formato:
 * { "codigo": "CREDITO_EXCEDIDO", "mensaje": "...", "detalle": {...}, "momento": "..." }
 * El "codigo" es lo que busca soporte; el "mensaje" es lo que lee el usuario.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger log = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(ReglaNegocioException.class)
    public ResponseEntity<Map<String, Object>> reglaNegocio(ReglaNegocioException e) {
        log.info("Regla de negocio {}: {}", e.getCodigo(), e.getMessage());
        return respuesta(HttpStatus.valueOf(e.getEstadoHttp()), e.getCodigo(), e.getMessage(), e.getDetalle());
    }

    @ExceptionHandler(NoEncontradoException.class)
    public ResponseEntity<Map<String, Object>> noEncontrado(NoEncontradoException e) {
        return respuesta(HttpStatus.NOT_FOUND, "NO_ENCONTRADO", e.getMessage(), Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validacion(MethodArgumentNotValidException e) {
        Map<String, Object> campos = e.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(f -> f.getField(),
                        f -> String.valueOf(f.getDefaultMessage()), (a, b) -> a, LinkedHashMap::new));
        return respuesta(HttpStatus.BAD_REQUEST, "PETICION_INVALIDA", "Revisa los campos de la petición", campos);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> jsonIlegible(HttpMessageNotReadableException e) {
        return respuesta(HttpStatus.BAD_REQUEST, "PETICION_INVALIDA", "El cuerpo JSON no se puede leer", Map.of());
    }

    /** Cualquier otro fallo es un error nuestro: se registra completo y la transacción ya se ha deshecho. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> inesperado(Exception e) {
        // Errores HTTP propios de Spring (ruta inexistente, método no permitido...): se respeta su código
        if (e instanceof ErrorResponse er) {
            return respuesta(HttpStatus.valueOf(er.getStatusCode().value()), "PETICION_INVALIDA",
                    e.getMessage(), Map.of());
        }
        log.error("Error inesperado", e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO",
                "Error interno; no se ha guardado nada. Avisa a soporte.", Map.of());
    }

    private ResponseEntity<Map<String, Object>> respuesta(HttpStatus estado, String codigo, String mensaje,
                                                          Map<String, Object> detalle) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("codigo", codigo);
        cuerpo.put("mensaje", mensaje);
        cuerpo.put("detalle", detalle);
        cuerpo.put("momento", OffsetDateTime.now().toString());
        return ResponseEntity.status(estado).body(cuerpo);
    }
}
