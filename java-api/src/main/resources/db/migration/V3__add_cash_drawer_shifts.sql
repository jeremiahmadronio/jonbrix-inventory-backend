CREATE TABLE IF NOT EXISTS cash_drawer_shifts (
    shift_id BIGSERIAL PRIMARY KEY,
    user_id BIGINT REFERENCES users(user_id),
    pos_terminal_id BIGINT REFERENCES pos_terminals(terminal_id),
    starting_cash NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    cash_sales NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    actual_count NUMERIC(12, 2),
    shift_notes TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'Open',
    opened_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    closed_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_cash_drawer_shifts_opened_at ON cash_drawer_shifts(opened_at DESC);
CREATE INDEX IF NOT EXISTS idx_cash_drawer_shifts_user_id ON cash_drawer_shifts(user_id);
