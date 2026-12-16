--liquibase formatted sql

--changeset mvm:accounting-tenant-002 splitStatements:false
-- Nepal's voucher practice and office expenses (accounting-service, per tenant schema).
--
-- Vouchers: every entry is a Journal (JV), Payment (PV), Receipt (RV) or Contra (CV) voucher, told apart by
-- whether cash, bank or wallet accounts (11xx) are credited, debited or both. Each type has its own gap-free
-- series per fiscal year (PV-2083/84-000001). Payment and receipt vouchers name whom the money went to or came
-- from, and the cheque or transfer number.
--
-- Cash limits (tax settings): a cash payment above cash_expense_limit (Income Tax Act 2058 s.21: Rs 50,000 at a
-- time, for a business with turnover above Rs 20 lakh) is not tax-deductible, so such entries are flagged; a cash
-- transaction above cash_transaction_cap (Nepal Rastra Bank, from 2026-01-15: Rs 5 lakh) is refused. Both are
-- settings because the law changes (the Economic Bill 2026 proposed Rs 25,000).

alter table journal_entries
    add column voucher_type    varchar(2)   not null default 'JV' check (voucher_type in ('JV', 'PV', 'RV', 'CV')),
    add column counterparty    varchar(150),
    add column instrument_no   varchar(40),
    add column cash_over_limit boolean      not null default false;

create index ix_journal_entries_type on journal_entries (voucher_type, entry_date);

alter table journal_drafts
    add column voucher_type    varchar(2)   not null default 'JV' check (voucher_type in ('JV', 'PV', 'RV', 'CV')),
    add column counterparty    varchar(150),
    add column instrument_no   varchar(40),
    add column cash_over_limit boolean      not null default false;

alter table tax_settings
    add column cash_expense_limit   numeric(14, 2) not null default 50000 check (cash_expense_limit > 0),
    add column cash_transaction_cap numeric(14, 2) not null default 500000 check (cash_transaction_cap > 0);

-- How an account is shown in the profit and loss statement, and whether its expense counts for income tax.
alter table accounts
    add column report_group   varchar(40),
    add column tax_deductible boolean not null default true;

update accounts set report_group = 'Cost of services' where code in ('5110', '5120', '5130');
update accounts set report_group = 'Finance costs' where code = '5140';
update accounts set report_group = 'Staff costs' where code = '5210';
update accounts set report_group = 'Office and administrative expenses' where code in ('5220', '5230', '5290');
update accounts set name = 'Office rent' where code = '5220' and name = 'Rent';

-- Accounts a Nepali office books to. Codes: 111x cash in hand, 112x banks, 113x wallets; 12xx advances and deposits;
-- 15xx fixed assets by Income Tax Act depreciation pool; 52xx-56xx expenses.
insert into accounts (id, code, name, type, system, description, report_group, tax_deductible, created_at, updated_at) values
    (gen_random_uuid(), '1111', 'Petty cash', 'ASSET', false, 'Small office payments; topped up from the bank by a contra voucher.', null, true, now(), now()),
    (gen_random_uuid(), '1210', 'Advances to staff', 'ASSET', false, 'Salary and travel advances, settled against salary or bills.', null, true, now(), now()),
    (gen_random_uuid(), '1220', 'Prepaid expenses', 'ASSET', false, 'Rent, insurance or renewals paid ahead.', null, true, now(), now()),
    (gen_random_uuid(), '1230', 'Deposits (rent, utilities)', 'ASSET', false, null, null, true, now(), now()),
    (gen_random_uuid(), '1510', 'Buildings and structures (pool A)', 'ASSET', false, 'Income Tax Act Schedule 2 pool A, 5%.', null, true, now(), now()),
    (gen_random_uuid(), '1520', 'Computers, furniture and office equipment (pool B)', 'ASSET', false, 'Pool B, 25%.', null, true, now(), now()),
    (gen_random_uuid(), '1530', 'Vehicles (pool C)', 'ASSET', false, 'Pool C, 20%.', null, true, now(), now()),
    (gen_random_uuid(), '1540', 'Other fixed assets (pool D)', 'ASSET', false, 'Pool D, 15%.', null, true, now(), now()),
    (gen_random_uuid(), '1590', 'Accumulated depreciation', 'ASSET', false, 'Credit balance: reduces the fixed assets above.', null, true, now(), now()),
    (gen_random_uuid(), '2140', 'Salaries payable', 'LIABILITY', false, null, null, true, now(), now()),
    (gen_random_uuid(), '2150', 'Social Security Fund payable', 'LIABILITY', false, '31% of basic salary (11% employee, 20% employer), due to SSF monthly.', null, true, now(), now()),
    (gen_random_uuid(), '2160', 'Accrued expenses (audit fee, utilities)', 'LIABILITY', false, null, null, true, now(), now()),
    (gen_random_uuid(), '2230', 'TDS payable on salaries and other payments', 'LIABILITY', false, 'Salary tax (1% social security tax for staff outside SSF), rent and fees withheld by voucher; deposit by the 25th of the next month.', null, true, now(), now()),
    (gen_random_uuid(), '5211', 'Allowances and festival allowance (Dashain)', 'EXPENSE', false, null, 'Staff costs', true, now(), now()),
    (gen_random_uuid(), '5212', 'Employer''s SSF contribution (20%)', 'EXPENSE', false, null, 'Staff costs', true, now(), now()),
    (gen_random_uuid(), '5213', 'Staff welfare and refreshment', 'EXPENSE', false, null, 'Staff costs', true, now(), now()),
    (gen_random_uuid(), '5214', 'Staff training', 'EXPENSE', false, null, 'Staff costs', true, now(), now()),
    (gen_random_uuid(), '5215', 'Gratuity and leave encashment', 'EXPENSE', false, null, 'Staff costs', true, now(), now()),
    (gen_random_uuid(), '5231', 'Electricity', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5232', 'Water', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5233', 'Telephone and internet', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5234', 'Postage and courier', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5240', 'Printing and stationery', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5241', 'Repairs and maintenance', 'EXPENSE', false, 'Income Tax Act s.16: within 7% of the pool''s value; the rest is added to the pool.', 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5242', 'Fuel and vehicle running', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5243', 'Travel and conveyance', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5244', 'Cleaning and security', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5245', 'Board meeting allowance', 'EXPENSE', false, 'TDS 15% (final withholding).', 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5246', 'Audit fee', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5247', 'Legal and professional fees', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5248', 'Renewal, registration and local taxes', 'EXPENSE', false, 'Company registrar renewal, ward/municipal business tax, licences.', 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5249', 'Insurance', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5250', 'Advertisement and marketing', 'EXPENSE', false, null, 'Selling and marketing', true, now(), now()),
    (gen_random_uuid(), '5251', 'Guest entertainment', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5252', 'Newspapers and periodicals', 'EXPENSE', false, null, 'Office and administrative expenses', true, now(), now()),
    (gen_random_uuid(), '5253', 'Donations and gifts', 'EXPENSE', false, 'Deductible only to approved organisations, within the s.12 limit; the tax return adds back the rest.', 'Office and administrative expenses', false, now(), now()),
    (gen_random_uuid(), '5254', 'Fines and penalties', 'EXPENSE', false, 'Never tax-deductible (s.21).', 'Office and administrative expenses', false, now(), now()),
    (gen_random_uuid(), '5260', 'Depreciation', 'EXPENSE', false, 'Book depreciation; the tax return uses the Schedule 2 pools instead.', 'Depreciation', true, now(), now()),
    (gen_random_uuid(), '5270', 'Interest on loans', 'EXPENSE', false, null, 'Finance costs', true, now(), now())
on conflict (code) do nothing;
