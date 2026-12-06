CREATE TABLE product(
                           id BIGINT generated always as identity PRIMARY KEY,
                           product_name   VARCHAR(100) NOT NULL UNIQUE,
                           stock_quantity int NOT NULL CHECK (stock_quantity >= 0),
                           price          numeric(12,2) NOT NULL CHECK (price >= 0),
                           version      BIGINT NOT NULL DEFAULT 0
);

INSERT INTO product (product_name, stock_quantity, price) VALUES
                                                              ('Laptop',        10, 3499.99),
                                                              ('Mysz',          50,   89.50),
                                                              ('Klawiatura',    30,  249.00),
                                                              ('Monitor',       15, 1199.00),
                                                              ('Słuchawki',     25,  399.90),
                                                              ('Kamera',         5,  329.00);