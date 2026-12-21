# Modelo de datos

## Datos maestros y transaccionales

| Tabla | Tipo | SAP | Por qué |
|---|---|---|---|
| cliente | Maestro | KNA1 | Se da de alta una vez; lo usan todos sus pedidos y facturas |
| material | Maestro | MARA | Catálogo estable; el precio se copia a cada línea de pedido |
| cuenta | Maestro | Plan de cuentas (SKA1) | Fijo (430, 477, 572, 700); lo usan todos los apuntes |
| pedido_venta + linea_pedido | Transaccional | VBAK / VBAP | Nace cuando el cliente pide; guarda el precio de ese momento |
| entrega + linea_entrega | Transaccional | LIKP / LIPS | Nace del pedido; puede haber varias (entregas parciales) |
| factura + linea_factura | Transaccional | VBRK / VBRP | Nace de una entrega; fija vencimiento = fecha + dias_pago |
| cobro | Transaccional | Cobro en FI | Nace de un pago contra una factura |
| asiento + apunte | Transaccional | BKPF / BSEG | Nace de cada factura y de cada cobro; debe = haber |

**Reglas de diseño**

1. Las transaccionales apuntan a las maestras con claves foráneas, nunca al revés.
2. Lo que puede cambiar en el maestro (precio, IVA) se **copia** al documento al crearlo.
3. Saldos, deuda y «vencida» se **calculan**, no se guardan.
4. Los estados solo existen en documentos (pedido, factura), nunca en maestros.
5. Las transaccionales siguen el patrón cabecera + posiciones.

## Diagrama entidad-relación

```mermaid
erDiagram
    CLIENTE ||--o{ PEDIDO_VENTA : "hace"
    PEDIDO_VENTA ||--|{ LINEA_PEDIDO : "tiene"
    MATERIAL ||--o{ LINEA_PEDIDO : "se pide en"
    PEDIDO_VENTA ||--o{ ENTREGA : "se entrega en"
    ENTREGA ||--|{ LINEA_ENTREGA : "tiene"
    LINEA_PEDIDO ||--o{ LINEA_ENTREGA : "se sirve en"
    ENTREGA ||--o| FACTURA : "se factura en"
    FACTURA ||--|{ LINEA_FACTURA : "tiene"
    LINEA_ENTREGA ||--o| LINEA_FACTURA : "se factura en"
    FACTURA ||--o{ COBRO : "se cobra con"
    FACTURA ||--o| ASIENTO : "genera"
    COBRO ||--o| ASIENTO : "genera"
    ASIENTO ||--|{ APUNTE : "tiene"
    CUENTA ||--o{ APUNTE : "recibe"

    CLIENTE {
        bigint id PK
        varchar nif UK
        varchar nombre
        int dias_pago
        numeric limite_credito
        boolean activo
    }
    MATERIAL {
        bigint id PK
        varchar codigo UK
        varchar descripcion
        numeric precio
        numeric iva_pct
    }
    CUENTA {
        varchar codigo PK
        varchar nombre
    }
    PEDIDO_VENTA {
        bigint id PK
        bigint cliente_id FK
        date fecha
        varchar estado
    }
    LINEA_PEDIDO {
        bigint id PK
        bigint pedido_id FK
        int posicion
        bigint material_id FK
        numeric cantidad
        numeric precio "copia del maestro"
        numeric iva_pct "copia del maestro"
    }
    ENTREGA {
        bigint id PK
        bigint pedido_id FK
        date fecha
    }
    LINEA_ENTREGA {
        bigint id PK
        bigint entrega_id FK
        bigint linea_pedido_id FK
        numeric cantidad
    }
    FACTURA {
        bigint id PK
        bigint entrega_id FK "UNIQUE: una por entrega"
        date fecha
        date vencimiento
        numeric base
        numeric iva
        numeric total
        varchar estado
    }
    LINEA_FACTURA {
        bigint id PK
        bigint factura_id FK
        bigint linea_entrega_id FK
        numeric cantidad
        numeric precio
        numeric iva_pct
        numeric base
    }
    COBRO {
        bigint id PK
        bigint factura_id FK
        date fecha
        numeric importe
    }
    ASIENTO {
        bigint id PK
        date fecha
        bigint factura_id FK "o"
        bigint cobro_id FK "uno de los dos"
    }
    APUNTE {
        bigint id PK
        bigint asiento_id FK
        varchar cuenta_codigo FK
        numeric debe
        numeric haber
    }
```

## Estados

| Documento | Estados | Qué lo hace avanzar |
|---|---|---|
| Pedido | `ABIERTO → ENTREGADO_PARCIAL → ENTREGADO → FACTURADO → COBRADO` | Entregas, facturas y cobros de sus documentos hijos |
| Factura | `PENDIENTE → COBRADA_PARCIAL → COBRADA` | Suma de sus cobros frente al total |

Los estados no se «empujan» a mano: `EstadoService` los recalcula a partir de los
documentos que existen, así nunca contradicen los datos. «Vencida» no es un estado: es
`estado <> 'COBRADA' AND vencimiento < fecha de hoy`.

## Asientos contables

| Evento | Debe | Haber |
|---|---|---|
| Factura | 430 Clientes (total) | 700 Ventas (base) · 477 IVA repercutido (cuota) |
| Cobro | 572 Bancos (importe) | 430 Clientes (importe) |

Si la cuota de IVA es 0 (material exento), el apunte de 477 se omite (ver INC-0002).

## Restricciones que protegen los datos

| Restricción | Qué impide |
|---|---|
| `CHECK (cantidad > 0)` | Líneas con cantidad cero o negativa |
| `CHECK (estado IN (...))` | Estados inventados |
| `factura.entrega_id UNIQUE` | Facturar dos veces la misma entrega |
| `CHECK (total = base + iva)` | Totales que no suman |
| `CHECK (vencimiento >= fecha)` | Vencimientos anteriores a la factura |
| `CHECK (num_nonnulls(factura_id, cobro_id) = 1)` | Asientos sin origen o con dos orígenes |
| `CHECK` en `apunte` | Apuntes a cero o con debe y haber a la vez |

El cuadre de cada asiento (suma del debe = suma del haber) no cabe en un `CHECK`,
porque implica varias filas: lo garantiza `ContabilidadService` y lo vigila
`sql/consultas/08_cuadre_contable.sql`.
