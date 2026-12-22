-- Demo data for local development and tests. Matches the user in infra/keycloak/scms-realm.json.
-- Login: resident@demo.scms.local / 0123456789, password Resident@123, X-Tenant-ID 11111111-1111-4111-8111-111111111111
INSERT INTO tenants (id, tenant_code, tenant_name, tenant_type, address_line1, city, state, postal_code, total_units, subscription_plan, subscription_start)
VALUES ('11111111-1111-4111-8111-111111111111', 'DEMO', 'Demo Residences', 'condominium', '1 Jalan Demo', 'Kuala Lumpur', 'WP Kuala Lumpur', '50000', 100, 'standard', CURRENT_DATE)
ON CONFLICT DO NOTHING;

INSERT INTO users (id, tenant_id, email, phone, full_name, role, status, email_verified_at, phone_verified_at)
VALUES ('22222222-2222-4222-8222-222222222222', '11111111-1111-4111-8111-111111111111', 'resident@demo.scms.local', '0123456789', 'Demo Resident', 'resident', 'active', NOW(), NOW())
ON CONFLICT DO NOTHING;

INSERT INTO units (id, tenant_id, unit_number, block, floor, unit_type, occupancy_status, owner_user_id)
VALUES ('33333333-3333-4333-8333-333333333333', '11111111-1111-4111-8111-111111111111', 'A-12-03', 'A', 12, '3br', 'owner_occupied', '22222222-2222-4222-8222-222222222222')
ON CONFLICT DO NOTHING;

INSERT INTO unit_residents (tenant_id, unit_id, user_id, resident_type, is_primary, move_in_date)
VALUES ('11111111-1111-4111-8111-111111111111', '33333333-3333-4333-8333-333333333333', '22222222-2222-4222-8222-222222222222', 'owner', true, CURRENT_DATE)
ON CONFLICT DO NOTHING;
