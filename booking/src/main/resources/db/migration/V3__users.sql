CREATE TABLE users (
  id            bigserial PRIMARY KEY,
  username      varchar(40) NOT NULL UNIQUE,
  password_hash varchar(80) NOT NULL
);
