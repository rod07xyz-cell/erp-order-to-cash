-- Pregunta de negocio: ¿qué pedidos tenemos atascados, sin entregar o entregados sin facturar?
-- Técnica: LEFT JOIN ... IS NULL para encontrar lo que NO tiene documento siguiente.
-- Cambia la fecha de corte por CURRENT_DATE para usarla en el día a día.
WITH params AS (SELECT DATE '2026-12-31' AS corte)
SELECT p.id AS pedido_id, c.nombre AS cliente, p.fecha, NULL::bigint AS entrega_id,
       'SIN ENTREGAR' AS situacion, (SELECT corte FROM params) - p.fecha AS dias_parado
  FROM pedido_venta p
  JOIN cliente c   ON c.id = p.cliente_id
  LEFT JOIN entrega e ON e.pedido_id = p.id
 WHERE e.id IS NULL
UNION ALL
SELECT p.id, c.nombre, p.fecha, NULL, 'ENTREGADO EN PARTE', (SELECT corte FROM params) - p.fecha
  FROM pedido_venta p
  JOIN cliente c ON c.id = p.cliente_id
 WHERE p.estado = 'ENTREGADO_PARCIAL'
UNION ALL
SELECT p.id, c.nombre, e.fecha, e.id, 'ENTREGA SIN FACTURAR', (SELECT corte FROM params) - e.fecha
  FROM entrega e
  JOIN pedido_venta p ON p.id = e.pedido_id
  JOIN cliente c      ON c.id = p.cliente_id
  LEFT JOIN factura f ON f.entrega_id = e.id
 WHERE f.id IS NULL
 ORDER BY dias_parado DESC, pedido_id;
