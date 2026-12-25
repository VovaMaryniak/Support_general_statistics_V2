-- Виконувач обов'язків керівника відділу технічної підтримки: менеджер, який на період відсутності керівника має його права
CREATE TABLE acting_heads (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT        NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    from_date     DATE          NOT NULL,
    to_date       DATE          NOT NULL,
    note          VARCHAR(500)  NOT NULL DEFAULT '',
    created_by    VARCHAR(200)  NOT NULL DEFAULT '',
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (to_date >= from_date)
);
CREATE INDEX acting_heads_dates_idx ON acting_heads (from_date, to_date);
