CREATE TABLE wallet_ledger (
    id bigserial PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES wallets (user_id),
    delta_paise bigint NOT NULL,
    idempotency_key varchar(80) NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE processed_requests (
    idempotency_key varchar(80) PRIMARY KEY,
    response text
);
