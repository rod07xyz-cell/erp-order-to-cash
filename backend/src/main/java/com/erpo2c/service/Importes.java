package com.erpo2c.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Redondeo de importes a céntimos. El dinero nunca va en double: siempre BigDecimal. */
final class Importes {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private Importes() {
    }

    static BigDecimal redondear(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_UP);
    }

    /** Base imponible de una línea: cantidad × precio, a céntimos. */
    static BigDecimal base(BigDecimal cantidad, BigDecimal precio) {
        return redondear(cantidad.multiply(precio));
    }

    /** Cuota de IVA de una base: base × % / 100, a céntimos. */
    static BigDecimal iva(BigDecimal base, BigDecimal ivaPct) {
        return redondear(base.multiply(ivaPct).divide(CIEN));
    }
}
