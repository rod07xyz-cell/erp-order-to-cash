-- Pregunta de negocio: ¿cuánto nos deben y desde cuándo? (informe de antigüedad, "aging")
-- Cada factura con importe pendiente cae en un tramo según los días que lleva vencida.
WITH params AS (SELECT DATE '2026-12-31' AS corte),
pendientes AS (
  SELECT f.id, f.vencimiento,
         f.total - COALESCE((SELECT sum(c.importe) FROM cobro c WHERE c.factura_id = f.id), 0) AS pendiente,
         (SELECT corte FROM params) - f.vencimiento AS dias_vencida
    FROM factura f
),
tramos AS (
  SELECT CASE
           WHEN dias_vencida <= 0  THEN '0. No vencida'
           WHEN dias_vencida <= 30 THEN '1. 1-30 días'
           WHEN dias_vencida <= 60 THEN '2. 31-60 días'
           WHEN dias_vencida <= 90 THEN '3. 61-90 días'
           ELSE                         '4. Más de 90 días'
         END AS tramo,
         pendiente
    FROM pendientes
   WHERE pendiente > 0
)
SELECT tramo,
       count(*)                                              AS facturas,
       sum(pendiente)                                        AS importe_pendiente,
       round(100.0 * sum(pendiente) / sum(sum(pendiente)) OVER (), 1) AS pct_del_total
  FROM tramos
 GROUP BY tramo
 ORDER BY tramo;
