-- Довідники для картки звернення: категорії користувачів (посади клієнтів) і заклади, з яких звертаються
CREATE TABLE directory_items (
    id         BIGSERIAL PRIMARY KEY,
    kind       VARCHAR(20)  NOT NULL,
    name       VARCHAR(300) NOT NULL,
    note       VARCHAR(500) NOT NULL DEFAULT '',
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_directory_items_kind_name ON directory_items (kind, lower(name));

-- Початкове наповнення — з уже заповнених звернень
INSERT INTO directory_items (kind, name)
SELECT 'POSITION', MIN(btrim(customer_position)) FROM interactions
WHERE btrim(customer_position) <> '' GROUP BY lower(btrim(customer_position));
INSERT INTO directory_items (kind, name)
SELECT 'ORG', MIN(btrim(customer_org)) FROM interactions
WHERE btrim(customer_org) <> '' AND length(btrim(customer_org)) <= 300 GROUP BY lower(btrim(customer_org));
