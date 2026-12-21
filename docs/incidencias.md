# Incidencias de soporte resueltas

Tres tickets simulados como los que llegarían a un equipo de soporte ERP. Cada uno
se reproduce con los datos por defecto (`python scripts/generar_datos.py --semilla 42`
sobre una base vacía). Al terminar, el script imprime los ids de las incidencias que
ha sembrado; si tus ids no coinciden con los de abajo, usa los que imprima.

| Ticket | Prioridad | Nivel | Resumen | Causa |
|---|---|---|---|---|
| INC-0001 | Media | N1 | No deja crear un pedido | Bloqueo por crédito (funcionamiento correcto) |
| INC-0002 | Alta | N2 | Una factura no aparece en contabilidad | Error de programa con el IVA al 0 % |
| INC-0003 | Media | N2 | El cliente ya pagó y le sigue saliendo vencida | Cobro imputado a otra factura |

---

## INC-0001 · «No me deja crear el pedido de este cliente»

- **Prioridad:** media · **Nivel:** N1 · **Fecha:** 18/02/2026
- **Usuario:** comercial de ventas
- **Síntoma, tal como lo cuenta:** «Intento meter un pedido de 416 € para Bermúdez y
  Marcos y me sale un error. Ayer sí me dejó.»

**Diagnóstico.** La API responde HTTP 422 con el código `CREDITO_EXCEDIDO`:

```json
{ "codigo": "CREDITO_EXCEDIDO",
  "mensaje": "Pedido bloqueado por crédito: el cliente tiene 394.87 € disponibles y el pedido suma 416.12 €",
  "detalle": { "clienteId": 8, "limiteCredito": 3000.00, "exposicionActual": 2605.13,
               "creditoDisponible": 394.87, "importePedido": 416.12 } }
```

Se comprueba qué compone esa exposición:

```sql
SELECT f.id, f.fecha, f.vencimiento, f.total,
       f.total - COALESCE((SELECT sum(importe) FROM cobro c WHERE c.factura_id = f.id), 0) AS pendiente
  FROM factura f
  JOIN entrega e      ON e.id = f.entrega_id
  JOIN pedido_venta p ON p.id = e.pedido_id
 WHERE p.cliente_id = 8
   AND f.estado <> 'COBRADA'
 ORDER BY f.fecha;
```

`GET /clientes/8` devuelve también `exposicionCredito` y `creditoDisponible`.

**Causa.** No es un error: el cliente tiene facturas sin cobrar y pedidos sin facturar
por 2.605,13 € con un límite de 3.000 €. El sistema hace lo que debe (regla 1).

**Solución.** Se explica al comercial y se le ofrecen dos salidas: esperar al cobro
pendiente (el crédito se libera solo al registrarlo) o pedir a finanzas que revise el
límite. Ninguna de las dos la decide soporte. Se cierra como *consulta / funcionamiento correcto*.

**Comprobación.** Tras registrar el cobro de la factura más antigua, `GET /clientes/8`
muestra crédito disponible suficiente y el pedido entra.

---

## INC-0002 · «La factura no aparece en contabilidad»

- **Prioridad:** alta (afecta al cierre contable) · **Nivel:** N2 · **Fecha:** enero 2026
- **Usuario:** administración
- **Síntoma, tal como lo cuenta:** «Le hemos dado a facturar la entrega del curso de
  ciberseguridad, nos ha dado error y en contabilidad no hay nada. ¿Se ha perdido la factura?»

**Diagnóstico.** Primero, ¿existe la factura o el asiento?

```sql
SELECT e.id AS entrega, f.id AS factura, a.id AS asiento
  FROM entrega e
  LEFT JOIN factura f ON f.entrega_id = e.id
  LEFT JOIN asiento a ON a.factura_id = f.id
 WHERE e.id = :entrega_id;
```

No hay ni factura ni asiento. En el log del backend aparece un error 500 por una
restricción de la tabla `apunte`:

```
ERROR: new row for relation "apunte" violates check constraint "apunte_check"
```

El material MAT-025 (formación) está exento de IVA (0 %). La primera versión del
servicio contable escribía siempre tres apuntes (430, 700 y 477) y el de 477 iba con
importe 0. La tabla prohíbe apuntes a cero (`CHECK ((debe > 0 AND haber = 0) OR (haber > 0 AND debe = 0))`),
así que la inserción fallaba.

**Por qué no se perdió nada.** Factura y asiento se guardan en la misma transacción
(`@Transactional`). Al fallar el asiento, PostgreSQL deshizo también la factura: no
quedó una factura sin contabilizar, que habría sido mucho peor (ventas y contabilidad
descuadradas). El usuario simplemente tiene que volver a facturar.

**Solución.** Corrección en `ContabilidadService.registrar`: se descartan los apuntes
con importe cero antes de validar el cuadre. Se añade el test
`facturaExentaDeIva()` para que no vuelva a pasar, y se vuelve a facturar la entrega.

**Comprobación.**

```sql
-- Las facturas con IVA exento tienen asiento de dos apuntes (430 / 700) y cuadran
SELECT a.factura_id, count(*) AS apuntes, sum(ap.debe) AS debe, sum(ap.haber) AS haber
  FROM asiento a JOIN apunte ap ON ap.asiento_id = a.id
 WHERE a.factura_id IN (SELECT factura_id FROM linea_factura GROUP BY factura_id HAVING bool_and(iva_pct = 0))
 GROUP BY a.factura_id;
```

Y la consulta `sql/consultas/08_cuadre_contable.sql` devuelve 0 filas.

---

## INC-0003 · «El cliente dice que ya pagó y le sigue saliendo vencida»

- **Prioridad:** media · **Nivel:** N2 · **Fecha:** octubre 2026
- **Usuario:** responsable de cobros
- **Síntoma, tal como lo cuenta:** «Familia Barrera nos manda el justificante de una
  transferencia de 810,70 € del 8 de octubre para pagar la factura 193, pero la 193 sigue
  pendiente y vencida desde agosto. Nos van a reclamar.»

**Diagnóstico.** Se buscan los cobros del cliente por ese importe:

```sql
SELECT c.id AS cobro, c.fecha, c.importe, c.factura_id, f.total, f.estado
  FROM cobro c
  JOIN factura f      ON f.id = c.factura_id
  JOIN entrega e      ON e.id = f.entrega_id
  JOIN pedido_venta p ON p.id = e.pedido_id
 WHERE p.cliente_id = 38
   AND c.importe = 810.70;
```

| cobro | fecha | importe | factura_id | total | estado |
|---|---|---|---|---|---|
| 371 | 2026-10-08 | 810,70 | 445 | 2.577,30 | COBRADA_PARCIAL |

El dinero entró, pero se imputó a la factura 445 (del 30/09, aún sin vencer) en lugar
de a la 193 (810,70 €, exactamente el importe pagado).

**Causa.** Error de imputación al registrar el cobro. La contabilidad está bien: la 430
es la cuenta del cliente, no de cada factura, así que su saldo es correcto. Lo que está
mal es a qué factura se aplicó el dinero.

**Solución.** Se reimputa por la API, sin tocar la base a mano:

```http
POST /cobros/371/reimputacion
{ "facturaId": 193 }
```

La API comprueba que las dos facturas son del mismo cliente y que el cobro cabe en lo
pendiente de la 193. Después recalcula los estados de ambas facturas y de sus pedidos.

**Comprobación.**

```sql
SELECT id, total, estado,
       (SELECT sum(importe) FROM cobro c WHERE c.factura_id = f.id) AS cobrado
  FROM factura f WHERE id IN (193, 445);
-- 193 → COBRADA (810,70) · 445 → PENDIENTE (sin cobros)
```

Se responde al cliente confirmando que la factura 193 está saldada.
