-- Pregunta de negocio: ¿cuánto facturamos cada mes y qué materiales tiran de las ventas?
-- Importes sin IVA (base imponible), que es lo que cuenta como venta en la 700.
SELECT date_trunc('month', f.fecha)::date        AS mes,
       m.codigo,
       m.descripcion,
       sum(lf.cantidad)                           AS unidades,
       sum(lf.base)                               AS ventas_sin_iva,
       round(100.0 * sum(lf.base)
             / sum(sum(lf.base)) OVER (PARTITION BY date_trunc('month', f.fecha)::date), 1)
                                                  AS pct_del_mes
  FROM factura f
  JOIN linea_factura lf ON lf.factura_id = f.id
  JOIN linea_entrega le ON le.id = lf.linea_entrega_id
  JOIN linea_pedido  lp ON lp.id = le.linea_pedido_id
  JOIN material      m  ON m.id  = lp.material_id
 GROUP BY 1, 2, 3
 ORDER BY mes, ventas_sin_iva DESC;
