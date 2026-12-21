package com.erpo2c.exception;

/** El documento o maestro pedido no existe. Se devuelve como HTTP 404. */
public class NoEncontradoException extends RuntimeException {

    public NoEncontradoException(String tipo, long id) {
        super(tipo + " " + id + " no existe");
    }
}
