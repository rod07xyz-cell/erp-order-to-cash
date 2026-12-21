-- Pregunta de negocio: desde que el cliente pide hasta que cobramos, ¿cuánto tarda cada etapa?
-- Mediana y percentil 90 (el 10 % más lento) de cada tramo del proceso, solo pedidos cobrados.
WITH tiempos AS (
  SELECT p.id,
         min(e.fecha) - p.fecha               AS pedido_a_entrega,
         min(f.fecha) - min(e.fecha)          AS entrega_a_factura,
         max(c.fecha) - min(f.fecha)          AS factura_a_cobro,
         max(c.fecha) - p.fecha               AS ciclo_completo
    FROM pedido_venta p
    JOIN entrega e ON e.pedido_id  = p.id
    JOIN factura f ON f.entrega_id = e.id
    JOIN cobro   c ON c.factura_id = f.id
   WHERE p.estado = 'COBRADO'
   GROUP BY p.id, p.fecha
)
SELECT etapa,
       count(*)                                                       AS pedidos,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY dias)              AS mediana_dias,
       percentile_cont(0.9) WITHIN GROUP (ORDER BY dias)              AS p90_dias
  FROM tiempos,
       LATERAL (VALUES (1, 'Pedido → entrega',  pedido_a_entrega),
                       (2, 'Entrega → factura', entrega_a_factura),
                       (3, 'Factura → cobro',   factura_a_cobro),
                       (4, 'Ciclo completo',    ciclo_completo)) AS v(orden, etapa, dias)
 GROUP BY orden, etapa
 ORDER BY orden;
