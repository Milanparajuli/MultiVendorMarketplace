--liquibase formatted sql

--changeset mvm:accounting-tenant-003 splitStatements:false
-- Fees stores pay for sponsored listings (deducted from their settlements).
insert into accounts (id, code, name, type, system, description, created_at, updated_at)
values (gen_random_uuid(), '4130', 'Advertising income (sponsored listings)', 'INCOME', true,
        'Fees stores pay for sponsored product placements; VAT on them is charged with the settlement.', now(), now())
on conflict do nothing;
