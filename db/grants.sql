-- Least-privilege grants for the runtime application role (wallet_app).
-- Run as the database owner after creating the wallet_app role and applying Flyway migrations.

revoke all on all tables in schema public from wallet_app;

grant usage on schema public to wallet_app;
grant select, insert on app_user, account, ledger_transaction, ledger_entry, idempotency_key, reconciliation to wallet_app;
grant update (balance_cents)  on account         to wallet_app;
grant update (transaction_id) on idempotency_key to wallet_app;
grant select, insert, update, delete on spring_session, spring_session_attributes to wallet_app;
