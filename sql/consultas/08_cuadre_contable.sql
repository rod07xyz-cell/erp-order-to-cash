-- Pregunta de negocio: ¿cuadran ventas y contabilidad? Control que haría auditoría.
-- DEBE DEVOLVER 0 FILAS. Cada fila es un problema distinto:
--   1. un asiento donde el debe no iguala al haber (rompe la partida doble)
--   2. una factura o un cobro sin su asiento (ventas no llegó a finanzas)
--   3. el saldo de la 430 Clientes no coincide con lo pendiente de cobro en facturas
SELECT 'ASIENTO DESCUADRADO' AS problema, a.id AS documento,
       sum(ap.debe) - sum(ap.haber) AS diferencia
  FROM asiento a JOIN apunte ap ON ap.asiento_id = a.id
 GROUP BY a.id
HAVING sum(ap.debe) <> sum(ap.haber)
UNION ALL
SELECT 'FACTURA SIN ASIENTO', f.id, f.total
  FROM factura f LEFT JOIN asiento a ON a.factura_id = f.id
 WHERE a.id IS NULL
UNION ALL
SELECT 'COBRO SIN ASIENTO', c.id, c.importe
  FROM cobro c LEFT JOIN asiento a ON a.cobro_id = c.id
 WHERE a.id IS NULL
UNION ALL
SELECT 'SALDO 430 ≠ FACTURAS PENDIENTES', NULL, dif
  FROM (SELECT (SELECT COALESCE(sum(debe - haber), 0) FROM apunte WHERE cuenta_codigo = '430')
             - (SELECT COALESCE(sum(total), 0) FROM factura)
             + (SELECT COALESCE(sum(importe), 0) FROM cobro) AS dif) x
 WHERE dif <> 0;
