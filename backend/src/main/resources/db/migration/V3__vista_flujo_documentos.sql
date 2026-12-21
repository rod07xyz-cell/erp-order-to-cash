-- =====================================================================
-- V3__vista_flujo_documentos.sql
-- Equivale al "flujo de documentos" de SAP (transacción VA03 > Flujo):
-- una fila por cada documento que cuelga de un pedido, en orden.
--
--   SELECT * FROM v_flujo_documentos WHERE pedido_id = 42;
-- =====================================================================
CREATE VIEW v_flujo_documentos AS
SELECT p.id AS pedido_id, 1 AS nivel, 'PEDIDO' AS tipo, p.id AS documento_id,
       p.fecha, p.estado,
       (SELECT round(sum(lp.cantidad * lp.precio * (1 + lp.iva_pct / 100)), 2)
          FROM linea_pedido lp WHERE lp.pedido_id = p.id) AS importe
  FROM pedido_venta p
UNION ALL
SELECT e.pedido_id, 2, 'ENTREGA', e.id, e.fecha, NULL, NULL
  FROM entrega e
UNION ALL
SELECT e.pedido_id, 3, 'FACTURA', f.id, f.fecha, f.estado, f.total
  FROM factura f JOIN entrega e ON e.id = f.entrega_id
UNION ALL
SELECT e.pedido_id, 4, 'COBRO', c.id, c.fecha, NULL, c.importe
  FROM cobro c JOIN factura f ON f.id = c.factura_id
               JOIN entrega e ON e.id = f.entrega_id
UNION ALL
SELECT e.pedido_id, 5, 'ASIENTO', a.id, a.fecha, NULL,
       (SELECT sum(ap.debe) FROM apunte ap WHERE ap.asiento_id = a.id)
  FROM asiento a
  LEFT JOIN cobro c   ON c.id = a.cobro_id
  JOIN factura f      ON f.id = COALESCE(a.factura_id, c.factura_id)
  JOIN entrega e      ON e.id = f.entrega_id;
