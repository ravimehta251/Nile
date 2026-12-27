CREATE TABLE owner_write_guard (
    owner_id BIGINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE note (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    note_text TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6),
    UNIQUE KEY note_owner_id (owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE candidate (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    note_id BIGINT NOT NULL,
    sentence_start INT NOT NULL,
    sentence_end INT NOT NULL,
    promisor_start INT NOT NULL,
    promisor_end INT NOT NULL,
    recipient TEXT NOT NULL,
    recipient_start INT NOT NULL,
    recipient_end INT NOT NULL,
    item TEXT NOT NULL,
    item_start INT NOT NULL,
    item_end INT NOT NULL,
    due_date DATE NOT NULL,
    due_date_start INT NOT NULL,
    due_date_end INT NOT NULL,
    due_date_inferred BOOLEAN NOT NULL,
    UNIQUE KEY candidate_owner_id (owner_id, id),
    UNIQUE KEY candidate_occurrence (owner_id, note_id, sentence_start, sentence_end),
    CONSTRAINT candidate_note_fk FOREIGN KEY (owner_id, note_id) REFERENCES note (owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE commitment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    candidate_id BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    due_date DATE NOT NULL,
    due_date_note_id BIGINT NOT NULL,
    due_date_start INT NOT NULL,
    due_date_end INT NOT NULL,
    due_date_inferred BOOLEAN NOT NULL,
    UNIQUE KEY commitment_owner_id (owner_id, id),
    UNIQUE KEY commitment_per_candidate (owner_id, candidate_id),
    KEY commitment_due_today (owner_id, due_date, id),
    CONSTRAINT commitment_candidate_fk FOREIGN KEY (owner_id, candidate_id) REFERENCES candidate (owner_id, id),
    CONSTRAINT commitment_date_note_fk FOREIGN KEY (owner_id, due_date_note_id) REFERENCES note (owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE follow_up_task (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    commitment_id BIGINT NOT NULL,
    status VARCHAR(8) NOT NULL DEFAULT 'open',
    UNIQUE KEY follow_up_task_per_commitment (owner_id, commitment_id),
    UNIQUE KEY follow_up_task_owner_commitment_id (owner_id, commitment_id, id),
    CONSTRAINT follow_up_task_commitment_fk FOREIGN KEY (owner_id, commitment_id) REFERENCES commitment (owner_id, id),
    CHECK (status = 'open')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE confirmation_receipt (
    owner_id BIGINT NOT NULL,
    idempotency_key VARBINARY(128) NOT NULL,
    candidate_id BIGINT NOT NULL,
    accepted BOOLEAN NOT NULL,
    commitment_id BIGINT NOT NULL,
    task_id BIGINT NOT NULL,
    http_status SMALLINT NOT NULL,
    status VARCHAR(9) NOT NULL,
    task_status VARCHAR(8) NOT NULL,
    version BIGINT NOT NULL,
    etag VARCHAR(24) NOT NULL,
    PRIMARY KEY (owner_id, idempotency_key),
    CONSTRAINT receipt_candidate_fk FOREIGN KEY (owner_id, candidate_id) REFERENCES candidate (owner_id, id),
    CONSTRAINT receipt_task_fk FOREIGN KEY (owner_id, commitment_id, task_id)
        REFERENCES follow_up_task (owner_id, commitment_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Keep the saved source for audit while making an unsupported current date unavailable.
CREATE SQL SECURITY INVOKER VIEW current_commitment_due_date AS
SELECT c.owner_id, c.id AS commitment_id,
       CASE WHEN n.revoked_at IS NULL THEN 'supported' ELSE 'unknown' END AS evidence_status,
       CASE WHEN n.revoked_at IS NULL THEN c.due_date END AS due_date,
       CASE WHEN n.revoked_at IS NULL THEN c.due_date_note_id END AS note_id,
       CASE WHEN n.revoked_at IS NULL THEN c.due_date_start END AS start_offset,
       CASE WHEN n.revoked_at IS NULL THEN c.due_date_end END AS end_offset,
       CASE WHEN n.revoked_at IS NULL THEN c.due_date_inferred END AS inferred
FROM commitment c
JOIN note n ON n.owner_id = c.owner_id AND n.id = c.due_date_note_id;
