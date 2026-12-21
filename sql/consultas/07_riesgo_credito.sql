-- Pregunta de negocio: ¿qué clientes están cerca o por encima de su límite de crédito?
-- Exposición = facturas pendientes de cobro + pedidos aún no facturados (como SAP FD32).
-- Se listan los que usan el 80 % o más; por encima del 100 % el siguiente pedido se bloqueará.
WITH deuda AS (
  SELECT p.cliente_id,
         sum(f.total - COALESCE((SELECT sum(c.importe) FROM cobro c WHERE c.factura_id = f.id), 0)) AS facturas_pendientes
    FROM factura f
    JOIN entrega e      ON e.id = f.entrega_id
    JOIN pedido_venta p ON p.id = e.pedido_id
   GROUP BY p.cliente_id
),
sin_facturar AS (
  SELECT p.cliente_id,
         sum((lp.cantidad - COALESCE(fac.cantidad, 0)) * lp.precio * (1 + lp.iva_pct / 100)) AS pedidos_abiertos
    FROM linea_pedido lp
    JOIN pedido_venta p ON p.id = lp.pedido_id
    LEFT JOIN (SELECT le.linea_pedido_id, sum(lf.cantidad) AS cantidad
                 FROM linea_factura lf JOIN linea_entrega le ON le.id = lf.linea_entrega_id
                GROUP BY le.linea_pedido_id) fac ON fac.linea_pedido_id = lp.id
   GROUP BY p.cliente_id
)
SELECT c.id, c.nombre, c.limite_credito,
       round(COALESCE(d.facturas_pendientes, 0), 2)                         AS facturas_pendientes,
       round(COALESCE(s.pedidos_abiertos, 0), 2)                            AS pedidos_abiertos,
       round(COALESCE(d.facturas_pendientes, 0) + COALESCE(s.pedidos_abiertos, 0), 2) AS exposicion,
       round(100 * (COALESCE(d.facturas_pendientes, 0) + COALESCE(s.pedidos_abiertos, 0))
             / NULLIF(c.limite_credito, 0), 1)                              AS pct_uso
  FROM cliente c
  LEFT JOIN deuda d        ON d.cliente_id = c.id
  LEFT JOIN sin_facturar s ON s.cliente_id = c.id
 WHERE COALESCE(d.facturas_pendientes, 0) + COALESCE(s.pedidos_abiertos, 0) >= 0.8 * c.limite_credito
 ORDER BY pct_uso DESC;
