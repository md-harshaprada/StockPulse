CREATE TABLE account_profile (
    username varchar(40) PRIMARY KEY,
    full_name varchar(100) NOT NULL DEFAULT '',
    phone varchar(30) NOT NULL DEFAULT '',
    address varchar(300) NOT NULL DEFAULT '',
    designation varchar(80) NOT NULL DEFAULT ''
);
