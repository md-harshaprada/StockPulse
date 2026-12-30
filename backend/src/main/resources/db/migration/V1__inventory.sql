CREATE TABLE product (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name varchar(120) NOT NULL,
    category varchar(80) NOT NULL,
    low_stock_threshold integer NOT NULL CHECK (low_stock_threshold >= 0),
    unit_cost numeric(12,2) NOT NULL CHECK (unit_cost >= 0)
);

CREATE TABLE batch (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id bigint NOT NULL REFERENCES product(id),
    code varchar(80) NOT NULL,
    expiry date NOT NULL,
    quantity integer NOT NULL CHECK (quantity >= 0),
    unit_cost numeric(12,2) NOT NULL CHECK (unit_cost >= 0),
    UNIQUE (product_id, code)
);

CREATE INDEX batch_expiry_idx ON batch (expiry, id) WHERE quantity > 0;

CREATE TABLE movement (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    batch_id bigint NOT NULL REFERENCES batch(id),
    kind varchar(20) NOT NULL CHECK (kind IN ('RESTOCK', 'SALE', 'RETURN', 'DAMAGE', 'EXPIRY_WRITE_OFF', 'SALE_REVERSAL')),
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_cost numeric(12,2) NOT NULL CHECK (unit_cost >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by text NOT NULL,
    reverses_id bigint UNIQUE REFERENCES movement(id),
    CHECK ((kind = 'SALE_REVERSAL') = (reverses_id IS NOT NULL))
);
