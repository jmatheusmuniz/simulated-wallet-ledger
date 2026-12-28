create table app_user (
  id             uuid primary key default gen_random_uuid(),
  handle         varchar(30)  not null unique check (handle ~ '^[a-z0-9_]{3,30}$'),
  display_name   varchar(60)  not null,
  password_hash  varchar(200),
  created_at     timestamptz  not null default now()
);

create table account (
  id             bigint generated always as identity primary key,
  user_id        uuid unique references app_user(id),
  kind           varchar(10) not null check (kind in ('CUSTOMER', 'ISSUER')),
  balance_cents  bigint      not null default 0,
  created_at     timestamptz not null default now(),
  check ((kind = 'CUSTOMER') = (user_id is not null)),
  constraint customer_balance_not_negative check (kind = 'ISSUER' or balance_cents >= 0)
);
create unique index only_one_issuer on account (kind) where kind = 'ISSUER';

create table ledger_transaction (
  id               uuid primary key default gen_random_uuid(),
  kind             varchar(15) not null check (kind in ('INITIAL_CREDIT', 'TRANSFER')),
  from_account_id  bigint not null references account(id),
  to_account_id    bigint not null references account(id),
  amount_cents     bigint not null check (amount_cents > 0),
  description      varchar(140),
  created_at       timestamptz not null default clock_timestamp(),
  check (from_account_id <> to_account_id)
);

create table ledger_entry (
  id                   bigint generated always as identity primary key,
  transaction_id       uuid   not null references ledger_transaction(id),
  account_id           bigint not null references account(id),
  amount_cents         bigint not null check (amount_cents <> 0),
  balance_after_cents  bigint not null,
  created_at           timestamptz not null default clock_timestamp(),
  unique (transaction_id, account_id)
);
create index ledger_entry_statement on ledger_entry (account_id, id desc);

create table idempotency_key (
  user_id         uuid        not null references app_user(id),
  key             uuid        not null,
  request_hash    char(64)    not null,
  transaction_id  uuid        references ledger_transaction(id),
  created_at      timestamptz not null default now(),
  primary key (user_id, key)
);

create table reconciliation (
  id                      bigint generated always as identity primary key,
  executed_at             timestamptz not null default now(),
  accounts                integer not null,
  transactions            bigint  not null,
  mismatched_accounts     integer not null,
  unbalanced_transactions integer not null,
  total_cents             bigint  not null
);
