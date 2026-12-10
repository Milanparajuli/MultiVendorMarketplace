-- A bank transfer, QR or cash payment left unchecked for a day is reported to finance staff once.
alter table manual_payments add column overdue_notified_at timestamptz;
