-- Pregunta de negocio: ¿de qué clientes dependemos? (análisis de Pareto)
-- Top 10 por facturación y qué porcentaje acumulado del total suman.
WITH por_cliente AS (
  SELECT c.id, c.nombre, sum(f.total) AS facturado
    FROM factura f
    JOIN entrega e      ON e.id = f.entrega_id
    JOIN pedido_venta p ON p.id = e.pedido_id
    JOIN cliente c      ON c.id = p.cliente_id
   GROUP BY c.id, c.nombre
),
ranking AS (
  SELECT *,
         rank() OVER (ORDER BY facturado DESC) AS puesto,
         round(100.0 * facturado / sum(facturado) OVER (), 1) AS pct,
         round(100.0 * sum(facturado) OVER (ORDER BY facturado DESC, id)
                     / sum(facturado) OVER (), 1)          AS pct_acumulado
    FROM por_cliente
)
SELECT puesto, nombre AS cliente, facturado, pct, pct_acumulado
  FROM ranking
 WHERE puesto <= 10
 ORDER BY puesto;
