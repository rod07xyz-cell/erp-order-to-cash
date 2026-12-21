package com.erpo2c.exception;

import java.util.Map;

/**
 * Una regla del proceso impide la operación (crédito excedido, cantidad mayor que la pendiente...).
 * Por defecto se devuelve como HTTP 422 (Unprocessable Content) con un código estable que
 * soporte puede buscar en los logs y en docs/incidencias.md.
 */
public class ReglaNegocioException extends RuntimeException {

    private final String codigo;
    private final int estadoHttp;
    private final Map<String, Object> detalle;

    public ReglaNegocioException(String codigo, String mensaje, Map<String, Object> detalle, int estadoHttp) {
        super(mensaje);
        this.codigo = codigo;
        this.detalle = detalle;
        this.estadoHttp = estadoHttp;
    }

    public ReglaNegocioException(String codigo, String mensaje, Map<String, Object> detalle) {
        this(codigo, mensaje, detalle, 422);
    }

    public ReglaNegocioException(String codigo, String mensaje) {
        this(codigo, mensaje, Map.of(), 422);
    }

    public String getCodigo() {
        return codigo;
    }

    public Map<String, Object> getDetalle() {
        return detalle;
    }

    public int getEstadoHttp() {
        return estadoHttp;
    }
}
