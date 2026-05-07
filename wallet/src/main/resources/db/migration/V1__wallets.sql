CREATE TABLE wallets (
    user_id bigint PRIMARY KEY,
    balance_paise bigint NOT NULL CHECK (balance_paise >= 0)
);

INSERT INTO wallets (user_id, balance_paise)
SELECT id, 1000000 FROM generate_series(1, 200) AS id;
