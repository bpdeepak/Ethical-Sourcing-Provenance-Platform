-- Stable ids so tests and clients can refer to the seeded rules
INSERT INTO rule (id, type, name, severity, params, enabled, created_at, updated_at) VALUES
  ('a1000000-0000-4000-8000-000000000001', 'YIELD_EXCEEDED',       'Yield exceeds reference',   'MEDIUM',   '{"tolerancePercent": 5}', true, now(), now()),
  ('a1000000-0000-4000-8000-000000000002', 'TRUST_SCORE_BELOW',    'Trust score below 50',      'HIGH',     '{"threshold": 50}',       true, now(), now()),
  ('a1000000-0000-4000-8000-000000000003', 'SUPPLIER_BANNED',      'Supplier banned',           'CRITICAL', '{}',                      true, now(), now()),
  ('a1000000-0000-4000-8000-000000000004', 'CERTIFICATE_EXPIRING', 'Certificate expiring soon', 'LOW',      '{"withinDays": 30}',      true, now(), now());

INSERT INTO yield_reference (input_material, output_material, input_unit, output_unit, min_yield, max_yield) VALUES
  ('COTTON',  'YARN',    'kg', 'kg',  0.85, 0.95),
  ('YARN',    'FABRIC',  'kg', 'm',   1.2,  1.6),
  ('FABRIC',  'GARMENT', 'm',  'pcs', 0.55, 0.83),
  ('COTTON',  'COTTON',  'kg', 'kg',  0,    1.0),
  ('YARN',    'YARN',    'kg', 'kg',  0,    1.0),
  ('FABRIC',  'FABRIC',  'm',  'm',   0,    1.0);
