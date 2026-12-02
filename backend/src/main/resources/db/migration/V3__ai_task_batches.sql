CREATE TABLE ai_task_batches (
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    board_id UUID NOT NULL REFERENCES boards (id) ON DELETE CASCADE,
    request_key UUID NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    response TEXT,
    PRIMARY KEY (user_id, board_id, request_key)
);
