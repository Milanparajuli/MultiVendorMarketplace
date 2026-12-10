-- When the account proved it owns its email address (a code sent there was entered); null until then.
alter table users add column email_verified_at timestamptz;
