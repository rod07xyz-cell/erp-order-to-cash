# Mini-ERP Order-to-Cash

Un ERP de ventas en miniatura que recorre el proceso **Order-to-Cash** como lo hace SAP
(módulos SD y FI): pedido → entrega → factura → cobro, y cada factura y cada cobro
generan automáticamente su asiento contable.

**Java 21 · Spring Boot · PostgreSQL 16 · Flyway · Python (pandas, matplotlib) · n8n · Docker**

## El problema

En una empresa, ventas y finanzas trabajan sobre los mismos hechos con objetivos
distintos: ventas quiere servir y facturar; finanzas quiere cobrar y que la contabilidad
cuadre. Un ERP existe para que los dos vean una sola verdad. Este proyecto reproduce
esa columna vertebral:

- **Datos maestros** (clientes, materiales, plan de cuentas) separados de los **documentos** (pedidos, entregas, facturas, cobros).
- **Flujo de documentos**: cada documento nace del anterior y se puede seguir de punta a punta.
- **Reglas de proceso** como el bloqueo por crédito.
- **Integración ventas-finanzas**: facturar y cobrar escriben en contabilidad en la misma transacción.

## El proceso

```mermaid
flowchart LR
    subgraph Maestros
        C[Cliente<br/>KNA1]
        M[Material<br/>MARA]
        PC[Plan de cuentas]
    end
    subgraph Ventas SD
        P[Pedido<br/>VBAK/VBAP] --> E[Entrega<br/>LIKP/LIPS] --> F[Factura<br/>VBRK/VBRP]
    end
    subgraph Finanzas FI
        CO[Cobro]
        A[(Asiento<br/>BKPF/BSEG)]
    end
    C --> P
    M --> P
    F --> CO
    F -- "430 a 700 + 477" --> A
    CO -- "572 a 430" --> A
    PC --> A
```

| Paso | Endpoint | Qué comprueba | Qué genera |
|---|---|---|---|
| Alta de cliente | `POST /clientes` | NIF único | Maestro de cliente |
| Pedido | `POST /pedidos` | **Crédito disponible** del cliente | Pedido con precios copiados del maestro |
| Entrega | `POST /pedidos/{id}/entregas` | No entregar más de lo pendiente | Entrega total o parcial |
| Factura | `POST /entregas/{id}/factura` | Entrega no facturada | Factura + asiento 430 / 700 / 477 |
| Cobro | `POST /facturas/{id}/cobros` | No cobrar más de lo pendiente | Cobro + asiento 572 / 430 |
| Consulta | `GET /pedidos/{id}` | | Flujo de documentos completo |
| Soporte | `POST /cobros/{id}/reimputacion` | Mismo cliente, cabe en lo pendiente | Mueve un cobro mal imputado |

## Reglas de negocio

1. **Bloqueo por crédito.** Un pedido se rechaza si la exposición del cliente (facturas sin cobrar + pedidos sin facturar) más el nuevo importe supera su límite de crédito.
2. **Entrega.** Nunca más cantidad de la pendiente en cada posición; se admiten entregas parciales.
3. **Factura.** Una sola por entrega. Vencimiento = fecha de factura + días de pago del cliente.
4. **Asiento de factura** en la misma transacción: 430 Clientes al debe por el total; 700 Ventas (base) y 477 IVA repercutido (cuota) al haber.
5. **Cobro.** 572 Bancos al debe y 430 Clientes al haber, nunca por más de lo pendiente. Actualiza los estados de la factura y del pedido.

Cada error devuelve un JSON con un código estable (`CREDITO_EXCEDIDO`, `COBRO_EXCEDE_PENDIENTE`...) que es lo que buscaría soporte en los logs.

Modelo de datos completo, diagrama entidad-relación y equivalencias con SAP: [`docs/modelo-datos.md`](docs/modelo-datos.md).

## Cómo ejecutarlo

Necesitas Docker Desktop, JDK 21, Maven y Python 3.12+.

```bash
# 1. Base de datos (PostgreSQL 16 en el puerto 5432)
docker compose up -d

# 2. API (aplica las migraciones Flyway y arranca en http://localhost:8080)
cd backend && mvn spring-boot:run

# 3. En otra terminal: un año de actividad simulada a través de la API
pip install -r scripts/requirements.txt
python scripts/generar_datos.py
```

Tests (usan la base `erp_test`, que Docker crea la primera vez): `cd backend && mvn test`.

Para empezar de cero: `docker compose down -v`, `docker compose up -d` y vuelve a arrancar la API.

Para probar a mano un pedido completo: [`docs/peticiones.http`](docs/peticiones.http).

## Estructura

```
docker-compose.yml              PostgreSQL local (+ base erp_test para los tests)
backend/                        API Spring Boot (Maven)
  src/main/java/com/erpo2c/
    api/                        Controladores HTTP y formato de errores
    service/                    Reglas de negocio, contabilidad y estados
    repository/                 SQL escrito a mano con JdbcTemplate
    dto/                        Cuerpos JSON de entrada con validación
  src/main/resources/db/migration/
    V1__esquema.sql             Tablas, claves y restricciones
    V2__maestros.sql            Plan de cuentas y 25 materiales
    V3__vista_flujo_documentos.sql
  src/test/java/                Un test JUnit por regla de negocio
scripts/generar_datos.py        Simulación de 2026 a través de la API
sql/consultas/                  8 consultas de negocio comentadas
notebooks/analisis_cobros.ipynb Análisis de ventas y cobros
n8n/                            Integración CRM → ERP
docs/                           Modelo de datos, incidencias de soporte, peticiones de ejemplo
```

## Resultados del análisis

Con los datos por defecto (semilla 42): 553 pedidos de 60 clientes, 735.553 € facturados con IVA y 47 pedidos bloqueados por crédito (33 de ellos de los dos clientes de mayor riesgo). La consulta de cuadre contable devuelve 0 filas.

![Ventas por mes](docs/img/ventas_mes.png)

![Antigüedad de la deuda](docs/img/antiguedad_deuda.png)

- De los 142 k€ pendientes a 31/12, el 60 % aún no ha vencido, pero 15 k€ (19 facturas) llevan más de 90 días vencidos.
- Solo el 44 % de los cobros llega en plazo; el DSO de diciembre es de 73 días.
- El ciclo completo, de pedido a cobro, tiene una mediana de 55 días: 4 hasta la entrega y 51 hasta el cobro.

Detalle y conclusiones: [`notebooks/analisis_cobros.ipynb`](notebooks/analisis_cobros.ipynb).

### Las 8 consultas

| Archivo | Pregunta de negocio | Técnica SQL |
|---|---|---|
| `01_ventas_mes.sql` | ¿Cuánto facturamos al mes y con qué materiales? | `GROUP BY`, `date_trunc`, ventana |
| `02_pendientes.sql` | ¿Qué pedidos están atascados? | `LEFT JOIN … IS NULL` |
| `03_antiguedad_deuda.sql` | ¿Cuánto nos deben y desde cuándo? | `CASE` por tramos |
| `04_dso_mensual.sql` | ¿Cuántos días tardamos en cobrar? | `generate_series`, saldo contable |
| `05_ciclo_pedido_cobro.sql` | ¿Cuánto tarda cada etapa del proceso? | `percentile_cont`, `LATERAL` |
| `06_top10_clientes.sql` | ¿De qué clientes dependemos? | `rank()`, `SUM() OVER` acumulado |
| `07_riesgo_credito.sql` | ¿Quién está cerca de su límite? | Subconsultas agregadas |
| `08_cuadre_contable.sql` | ¿Cuadran ventas y contabilidad? | Controles de integridad (0 filas) |

## Soporte

[`docs/incidencias.md`](docs/incidencias.md) documenta tres tickets resueltos con síntoma, consulta de diagnóstico, causa y solución:

- **INC-0001** «No me deja crear el pedido» → bloqueo por crédito (funcionamiento correcto).
- **INC-0002** «La factura no aparece en contabilidad» → fallo con el IVA al 0 %; la transacción deshizo factura y asiento juntos.
- **INC-0003** «Ya pagó y le sigue saliendo vencida» → cobro imputado a otra factura; se reimputa por la API.

## Integración

[`n8n/`](n8n/) contiene un workflow que, cuando un lead del CRM pasa a «Ganado», da de alta el cliente y crea el pedido en el ERP: una interfaz CRM → ERP.

## Decisiones técnicas

- **SQL a mano con `JdbcTemplate`, sin JPA:** cada consulta se ve y se puede explicar.
- **Bloqueos `SELECT … FOR UPDATE`:** dos pedidos simultáneos del mismo cliente no pueden saltarse juntos el límite de crédito.
- **Estados recalculados, no guardados a mano:** el estado de un pedido siempre se deriva de sus documentos.
- **Dinero en `BigDecimal` y `NUMERIC(12,2)`**, nunca en coma flotante.
- **Migraciones versionadas con Flyway:** el esquema vive en Git y se crea igual en cualquier máquina.
