--liquibase formatted sql

--changeset mvm:tenant-platform-002 splitStatements:false
-- Starter plans. They are ordinary data: the super-admin changes, retires or replaces them in the console.
insert into plans (id, code, name, description, monthly_price, active, created_at, updated_at, version) values
    ('01938000-0000-7000-8000-000000000001', 'STARTER', 'Starter', 'One store, cash on delivery.', 0, true, now(), now(), 0),
    ('01938000-0000-7000-8000-000000000002', 'GROWTH', 'Growth', 'Many stores, online payments and coupons.', 4999, true, now(), now(), 0),
    ('01938000-0000-7000-8000-000000000003', 'ENTERPRISE', 'Enterprise', 'Everything, no limits, own domain.', 19999, true, now(), now(), 0);

insert into plan_features (plan_id, feature) values
    ('01938000-0000-7000-8000-000000000001', 'CASH_ON_DELIVERY'),
    ('01938000-0000-7000-8000-000000000001', 'DEVICE_MANAGEMENT'),
    ('01938000-0000-7000-8000-000000000002', 'CASH_ON_DELIVERY'),
    ('01938000-0000-7000-8000-000000000002', 'DEVICE_MANAGEMENT'),
    ('01938000-0000-7000-8000-000000000002', 'PAYMENTS'),
    ('01938000-0000-7000-8000-000000000002', 'PAYMENT_ESEWA'),
    ('01938000-0000-7000-8000-000000000002', 'PAYMENT_KHALTI'),
    ('01938000-0000-7000-8000-000000000002', 'PAYMENT_BANK_TRANSFER'),
    ('01938000-0000-7000-8000-000000000002', 'COUPONS'),
    ('01938000-0000-7000-8000-000000000002', 'MULTI_VENDOR'),
    ('01938000-0000-7000-8000-000000000002', 'VENDOR_STAFF');

insert into plan_features (plan_id, feature)
select '01938000-0000-7000-8000-000000000003', f
from unnest(array ['PAYMENTS', 'PAYMENT_ESEWA', 'PAYMENT_KHALTI', 'PAYMENT_FONEPAY', 'PAYMENT_BANK_TRANSFER', 'CASH_ON_DELIVERY',
                   'COUPONS', 'MULTI_VENDOR', 'VENDOR_STAFF', 'DEVICE_MANAGEMENT', 'CUSTOM_DOMAIN']) as f;

insert into plan_limits (plan_id, quota, limit_value) values
    ('01938000-0000-7000-8000-000000000001', 'MAX_VENDORS', 1),
    ('01938000-0000-7000-8000-000000000001', 'MAX_PRODUCTS', 100),
    ('01938000-0000-7000-8000-000000000001', 'ORDERS_PER_MONTH', 500),
    ('01938000-0000-7000-8000-000000000002', 'MAX_VENDORS', 50),
    ('01938000-0000-7000-8000-000000000002', 'MAX_PRODUCTS', 5000),
    ('01938000-0000-7000-8000-000000000002', 'ORDERS_PER_MONTH', 20000);
