-- Pregunta de negocio: ¿cuántos días tardamos de media en cobrar? (DSO, Days Sales Outstanding)
-- DSO del mes = saldo de la 430 Clientes al cierre / ventas facturadas del mes × días del mes.
-- El saldo sale de la CONTABILIDAD (apuntes), no de las facturas: así se comprueba que cuadran.
WITH meses AS (
  SELECT generate_series(DATE '2026-01-01', DATE '2026-12-01', INTERVAL '1 month')::date AS inicio
),
calc AS (
  SELECT m.inicio,
         (m.inicio + INTERVAL '1 month - 1 day')::date AS cierre,
         (SELECT COALESCE(sum(ap.debe - ap.haber), 0)
            FROM apunte ap JOIN asiento a ON a.id = ap.asiento_id
           WHERE ap.cuenta_codigo = '430'
             AND a.fecha <= (m.inicio + INTERVAL '1 month - 1 day')::date) AS saldo_clientes,
         (SELECT COALESCE(sum(f.total), 0) FROM factura f
           WHERE date_trunc('month', f.fecha) = m.inicio) AS ventas_mes
    FROM meses m
)
SELECT to_char(inicio, 'YYYY-MM')                  AS mes,
       saldo_clientes,
       ventas_mes,
       round(saldo_clientes / NULLIF(ventas_mes, 0)
             * extract(day FROM cierre), 1)        AS dso_dias
  FROM calc
 ORDER BY inicio;
