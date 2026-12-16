-- The test container's stand-in for infra/postgres/init: the root database login (not a superuser) and closed doors.
CREATE ROLE mvm_admin LOGIN PASSWORD 'test-root-password-0123' CREATEDB CREATEROLE;
REVOKE CONNECT ON DATABASE postgres FROM PUBLIC;
GRANT CONNECT ON DATABASE postgres TO mvm_admin;
-- "test" plays mvm_platform: no marketplace login may open it.
REVOKE CONNECT ON DATABASE test FROM PUBLIC;
