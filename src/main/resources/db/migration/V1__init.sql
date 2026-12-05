CREATE TABLE customer(
  id BIGINT generated always as identity PRIMARY KEY,
  email VARCHAR(100) UNIQUE not null,
  name VARCHAR(100) NOT NULL,
  created_at timestamptz not null default CURRENT_TIMESTAMP
);
CREATE TABLE orders(
    id BIGINT generated always as identity PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    status VARCHAR(100) NOT NULL,
    total numeric(12,2) not null,
    created_at timestamptz not null default CURRENT_TIMESTAMP,
    CONSTRAINT fk_customer_id FOREIGN KEY (customer_id) REFERENCES customer(id)
);

CREATE TABLE order_item(
    id BIGINT generated always as identity PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_name VARCHAR(100) NOT NULL,
    quantity int CHECK(quantity >0) not null ,
    unit_price numeric(12,2) not null CHECK (unit_price >= 0),
    CONSTRAINT fk_order_id FOREIGN KEY (order_id) REFERENCES orders(id)
);

CREATE INDEX idx_orders_customer_id on orders(customer_id);
CREATE INDEX idx_order_item_order_id on order_item(order_id);