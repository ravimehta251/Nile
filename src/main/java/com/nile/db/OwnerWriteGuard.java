package com.nile.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class OwnerWriteGuard {
    private static final String LOCK_OWNER_FOR_WRITE = """
            SELECT owner_id FROM owner_write_guard WHERE owner_id = ? FOR UPDATE
            """;

    private final JdbcTemplate jdbc;

    public OwnerWriteGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockOwnerForWrite(long ownerId) {
        jdbc.update("""
                INSERT INTO owner_write_guard (owner_id) VALUES (?)
                ON DUPLICATE KEY UPDATE owner_id = owner_id
                """, ownerId);
        jdbc.queryForObject(LOCK_OWNER_FOR_WRITE, Long.class, ownerId);
    }
}
