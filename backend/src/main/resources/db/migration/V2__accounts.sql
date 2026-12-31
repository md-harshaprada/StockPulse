CREATE TABLE account (
    username varchar(40) PRIMARY KEY,
    password_hash varchar(100) NOT NULL,
    role varchar(10) NOT NULL CHECK (role IN ('OWNER', 'STAFF'))
);
