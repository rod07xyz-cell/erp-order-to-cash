-- =====================================================================
-- V1__esquema.sql · Mini-ERP Order-to-Cash
-- Orden de creación: primero los maestros (nadie depende de nada),
-- después los documentos en el orden del proceso, para que cada
-- clave foránea apunte a una tabla que ya existe.
-- =====================================================================

-- ---------------------------------------------------------------------
-- DATOS MAESTROS
-- ---------------------------------------------------------------------

-- Plan de cuentas (SAP: SKA1). Clave natural: el código contable.
CREATE TABLE cuenta (
  codigo  VARCHAR(10)  PRIMARY KEY,
  nombre  VARCHAR(100) NOT NULL
);

-- Cliente (SAP: KNA1). Solo datos estables y políticas; la deuda se calcula.
CREATE TABLE cliente (
  id              BIGSERIAL     PRIMARY KEY,
  nombre          VARCHAR(150)  NOT NULL,
  nif             VARCHAR(15)   NOT NULL UNIQUE,
  dias_pago       INTEGER       NOT NULL DEFAULT 30   CHECK (dias_pago BETWEEN 0 AND 180),
  limite_credito  NUMERIC(12,2) NOT NULL DEFAULT 0    CHECK (limite_credito >= 0),
  activo          BOOLEAN       NOT NULL DEFAULT TRUE,
  creado_en       TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Material (SAP: MARA). El precio y el IVA de aquí se COPIAN a cada línea.
CREATE TABLE material (
  id           BIGSERIAL     PRIMARY KEY,
  codigo       VARCHAR(20)   NOT NULL UNIQUE,
  descripcion  VARCHAR(150)  NOT NULL,
  unidad       VARCHAR(5)    NOT NULL DEFAULT 'UD',
  precio       NUMERIC(12,2) NOT NULL CHECK (precio >= 0),
  iva_pct      NUMERIC(4,2)  NOT NULL DEFAULT 21 CHECK (iva_pct IN (0, 4, 10, 21)),
  activo       BOOLEAN       NOT NULL DEFAULT TRUE
);

-- ---------------------------------------------------------------------
-- DATOS TRANSACCIONALES (cabecera + posiciones)
-- ---------------------------------------------------------------------

-- Pedido de venta (SAP: VBAK / VBAP)
CREATE TABLE pedido_venta (
  id          BIGSERIAL   PRIMARY KEY,
  cliente_id  BIGINT      NOT NULL REFERENCES cliente(id),
  fecha       DATE        NOT NULL,
  estado      VARCHAR(20) NOT NULL DEFAULT 'ABIERTO'
              CHECK (estado IN ('ABIERTO','ENTREGADO_PARCIAL','ENTREGADO','FACTURADO','COBRADO'))
);

CREATE TABLE linea_pedido (
  id           BIGSERIAL     PRIMARY KEY,
  pedido_id    BIGINT        NOT NULL REFERENCES pedido_venta(id),
  posicion     INTEGER       NOT NULL CHECK (posicion > 0),
  material_id  BIGINT        NOT NULL REFERENCES material(id),
  cantidad     NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
  precio       NUMERIC(12,2) NOT NULL CHECK (precio >= 0),   -- copia de material.precio
  iva_pct      NUMERIC(4,2)  NOT NULL,                       -- copia de material.iva_pct
  UNIQUE (pedido_id, posicion)
);

-- Entrega (SAP: LIKP / LIPS). Un pedido puede tener varias (parciales).
CREATE TABLE entrega (
  id         BIGSERIAL PRIMARY KEY,
  pedido_id  BIGINT    NOT NULL REFERENCES pedido_venta(id),
  fecha      DATE      NOT NULL
);

CREATE TABLE linea_entrega (
  id               BIGSERIAL     PRIMARY KEY,
  entrega_id       BIGINT        NOT NULL REFERENCES entrega(id),
  linea_pedido_id  BIGINT        NOT NULL REFERENCES linea_pedido(id),
  cantidad         NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
  UNIQUE (entrega_id, linea_pedido_id)
);

-- Factura (SAP: VBRK / VBRP). Una factura por entrega (UNIQUE).
CREATE TABLE factura (
  id           BIGSERIAL     PRIMARY KEY,
  entrega_id   BIGINT        NOT NULL UNIQUE REFERENCES entrega(id),
  fecha        DATE          NOT NULL,
  vencimiento  DATE          NOT NULL,
  base         NUMERIC(12,2) NOT NULL CHECK (base >= 0),
  iva          NUMERIC(12,2) NOT NULL CHECK (iva >= 0),
  total        NUMERIC(12,2) NOT NULL,
  estado       VARCHAR(20)   NOT NULL DEFAULT 'PENDIENTE'
               CHECK (estado IN ('PENDIENTE','COBRADA_PARCIAL','COBRADA')),
  CHECK (vencimiento >= fecha),
  CHECK (total = base + iva)
);

CREATE TABLE linea_factura (
  id                BIGSERIAL     PRIMARY KEY,
  factura_id        BIGINT        NOT NULL REFERENCES factura(id),
  linea_entrega_id  BIGINT        NOT NULL UNIQUE REFERENCES linea_entrega(id),
  cantidad          NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
  precio            NUMERIC(12,2) NOT NULL CHECK (precio >= 0),  -- copia de la línea de pedido
  iva_pct           NUMERIC(4,2)  NOT NULL,                      -- copia de la línea de pedido
  base              NUMERIC(12,2) NOT NULL CHECK (base >= 0)     -- cantidad × precio, redondeado
);

-- Cobro (FI). Puede haber varios por factura (cobros parciales).
CREATE TABLE cobro (
  id          BIGSERIAL     PRIMARY KEY,
  factura_id  BIGINT        NOT NULL REFERENCES factura(id),
  fecha       DATE          NOT NULL,
  importe     NUMERIC(12,2) NOT NULL CHECK (importe > 0)
);

-- Asiento contable (SAP: BKPF / BSEG). Nace de UNA factura o de UN cobro.
CREATE TABLE asiento (
  id           BIGSERIAL    PRIMARY KEY,
  fecha        DATE         NOT NULL,
  descripcion  VARCHAR(200) NOT NULL,
  factura_id   BIGINT       REFERENCES factura(id),
  cobro_id     BIGINT       REFERENCES cobro(id),
  CHECK (num_nonnulls(factura_id, cobro_id) = 1)
);

-- Cada apunte va al debe o al haber, nunca a los dos.
-- Que el asiento cuadre (suma debe = suma haber) lo garantiza el servicio
-- Java y lo vigila la consulta 08_cuadre_contable.sql.
CREATE TABLE apunte (
  id             BIGSERIAL     PRIMARY KEY,
  asiento_id     BIGINT        NOT NULL REFERENCES asiento(id),
  cuenta_codigo  VARCHAR(10)   NOT NULL REFERENCES cuenta(codigo),
  debe           NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (debe  >= 0),
  haber          NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (haber >= 0),
  CHECK ((debe > 0 AND haber = 0) OR (haber > 0 AND debe = 0))
);

-- ---------------------------------------------------------------------
-- ÍNDICES: PostgreSQL no indexa las claves foráneas solo; las fechas
-- se indexan porque casi todas las consultas de negocio filtran por ellas.
-- ---------------------------------------------------------------------
CREATE INDEX ix_pedido_cliente        ON pedido_venta (cliente_id);
CREATE INDEX ix_pedido_fecha          ON pedido_venta (fecha);
CREATE INDEX ix_linea_pedido_material ON linea_pedido (material_id);
CREATE INDEX ix_entrega_pedido        ON entrega (pedido_id);
CREATE INDEX ix_linea_entrega_lped    ON linea_entrega (linea_pedido_id);
CREATE INDEX ix_factura_fecha         ON factura (fecha);
CREATE INDEX ix_factura_vencimiento   ON factura (vencimiento);
CREATE INDEX ix_linea_factura_factura ON linea_factura (factura_id);
CREATE INDEX ix_cobro_factura         ON cobro (factura_id);
CREATE INDEX ix_cobro_fecha           ON cobro (fecha);
CREATE INDEX ix_asiento_factura       ON asiento (factura_id);
CREATE INDEX ix_asiento_cobro         ON asiento (cobro_id);
CREATE INDEX ix_apunte_asiento        ON apunte (asiento_id);
CREATE INDEX ix_apunte_cuenta         ON apunte (cuenta_codigo);
