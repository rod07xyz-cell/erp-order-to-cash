-- =====================================================================
-- V2__maestros.sql · Datos maestros iniciales
-- Las cuentas contables y el catálogo de materiales existen antes de
-- cualquier venta. Los clientes NO van aquí: se dan de alta por la API
-- (POST /clientes), igual que en un ERP real.
-- =====================================================================

-- Plan de cuentas mínimo para Order-to-Cash (Plan General Contable español)
INSERT INTO cuenta (codigo, nombre) VALUES
  ('430', 'Clientes'),
  ('477', 'Hacienda Pública, IVA repercutido'),
  ('572', 'Bancos e instituciones de crédito c/c vista'),
  ('700', 'Ventas de mercaderías');

-- Catálogo: material de oficina e informática para empresas (25 materiales).
-- El precio es sin IVA. MAT-025 es formación, exenta de IVA (0 %).
INSERT INTO material (codigo, descripcion, unidad, precio, iva_pct) VALUES
  ('MAT-001', 'Portátil 14" i5 16 GB',             'UD', 749.00, 21),
  ('MAT-002', 'Portátil 15" i7 32 GB',             'UD', 1129.00, 21),
  ('MAT-003', 'Monitor 24" Full HD',               'UD', 139.00, 21),
  ('MAT-004', 'Monitor 27" 4K',                    'UD', 329.00, 21),
  ('MAT-005', 'Docking station USB-C',             'UD', 159.00, 21),
  ('MAT-006', 'Teclado inalámbrico',               'UD', 39.90, 21),
  ('MAT-007', 'Ratón ergonómico',                  'UD', 29.90, 21),
  ('MAT-008', 'Auriculares con micrófono',         'UD', 59.00, 21),
  ('MAT-009', 'Webcam 1080p',                      'UD', 69.00, 21),
  ('MAT-010', 'Impresora láser multifunción',      'UD', 289.00, 21),
  ('MAT-011', 'Tóner negro alta capacidad',        'UD', 79.50, 21),
  ('MAT-012', 'Papel A4 80 g (caja 5 paquetes)',   'CJ', 24.90, 21),
  ('MAT-013', 'Disco SSD externo 1 TB',            'UD', 99.00, 21),
  ('MAT-014', 'Memoria USB 128 GB',                'UD', 14.90, 21),
  ('MAT-015', 'Router Wi-Fi 6',                    'UD', 129.00, 21),
  ('MAT-016', 'Switch 24 puertos gigabit',         'UD', 219.00, 21),
  ('MAT-017', 'Cable de red Cat6 (caja 305 m)',    'CJ', 119.00, 21),
  ('MAT-018', 'SAI 1500 VA',                       'UD', 239.00, 21),
  ('MAT-019', 'Silla ergonómica de oficina',       'UD', 249.00, 21),
  ('MAT-020', 'Mesa elevable eléctrica',           'UD', 449.00, 21),
  ('MAT-021', 'Lámpara LED de escritorio',         'UD', 34.90, 21),
  ('MAT-022', 'Licencia antivirus (1 año)',        'UD', 39.00, 21),
  ('MAT-023', 'Licencia ofimática (1 año)',        'UD', 99.00, 21),
  ('MAT-024', 'Servicio de instalación (hora)',    'H',  45.00, 21),
  ('MAT-025', 'Curso de formación en ciberseguridad', 'UD', 180.00, 0);
