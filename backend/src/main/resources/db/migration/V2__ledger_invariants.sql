create function forbid_ledger_change() returns trigger language plpgsql as $$
begin
  raise exception 'ledger is append-only (%)', tg_table_name;
end $$;

create trigger ledger_entry_append_only
  before update or delete on ledger_entry
  for each row execute function forbid_ledger_change();

create trigger ledger_transaction_append_only
  before update or delete on ledger_transaction
  for each row execute function forbid_ledger_change();

create function check_double_entry() returns trigger language plpgsql as $$
declare
  tx_id    uuid;
  total    integer;
  correct  integer;
begin
  if tg_table_name = 'ledger_transaction' then
    tx_id := new.id;
  else
    tx_id := new.transaction_id;
  end if;

  select count(*),
         count(*) filter (where (e.account_id = t.from_account_id and e.amount_cents = -t.amount_cents)
                             or (e.account_id = t.to_account_id   and e.amount_cents =  t.amount_cents))
    into total, correct
    from ledger_entry e
    join ledger_transaction t on t.id = e.transaction_id
   where t.id = tx_id;

  if total <> 2 or correct <> 2 then
    raise exception 'transaction % is not balanced', tx_id;
  end if;
  return null;
end $$;

create constraint trigger transaction_balanced
  after insert on ledger_transaction
  deferrable initially deferred
  for each row execute function check_double_entry();

create constraint trigger entry_balanced
  after insert on ledger_entry
  deferrable initially deferred
  for each row execute function check_double_entry();
