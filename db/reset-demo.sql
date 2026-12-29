-- Weekly demo reset (run as wallet_owner only, never as wallet_app).
-- Wipes sessions and ledger history in a single transaction, then re-seeds
-- ISSUER and the built-in fictitious contacts matching V4__seed_issuer_and_contacts.sql.

begin;

truncate spring_session_attributes, spring_session,
         app_user, account, ledger_transaction, ledger_entry,
         idempotency_key, reconciliation restart identity;

do $$
declare
  v_issuer_id      bigint;
  v_issuer_balance bigint;
  v_user_id        uuid;
  v_account_id     bigint;
  v_tx_id          uuid;
  v_contact        record;
  v_initial_credit constant bigint := 100000;
begin
  insert into account (kind) values ('ISSUER') returning id into v_issuer_id;

  for v_contact in
    select * from (values
      ('ana',   'Ana'),
      ('bruno', 'Bruno'),
      ('carla', 'Carla')
    ) as t(handle, display_name)
  loop
    insert into app_user (handle, display_name, password_hash)
    values (v_contact.handle, v_contact.display_name, null)
    returning id into v_user_id;

    insert into account (user_id, kind)
    values (v_user_id, 'CUSTOMER')
    returning id into v_account_id;

    update account
       set balance_cents = balance_cents - v_initial_credit
     where id = v_issuer_id
    returning balance_cents into v_issuer_balance;

    update account
       set balance_cents = balance_cents + v_initial_credit
     where id = v_account_id;

    insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents, description)
    values ('INITIAL_CREDIT', v_issuer_id, v_account_id, v_initial_credit, 'Initial fictitious credit')
    returning id into v_tx_id;

    insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
    values
      (v_tx_id, v_issuer_id,  -v_initial_credit, v_issuer_balance),
      (v_tx_id, v_account_id,  v_initial_credit, v_initial_credit);
  end loop;
end $$;

commit;
