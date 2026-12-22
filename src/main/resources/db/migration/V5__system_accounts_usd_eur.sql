-- One bank funding account per supported currency (INR was seeded in V2).
INSERT INTO accounts (id, owner_id, account_number, currency, is_system) VALUES
    ('00000000-0000-0000-0000-000000000002', NULL, 'SYSTEM-USD-0001', 'USD', TRUE),
    ('00000000-0000-0000-0000-000000000003', NULL, 'SYSTEM-EUR-0001', 'EUR', TRUE);
