package com.dsh.platform.portal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SqlSafetyCheckerTest {

    @Test
    void acceptsReadOnlyStatements() {
        assertTrue(SqlSafetyChecker.check("SELECT COUNT(*) FROM target_table").safe());
        assertTrue(SqlSafetyChecker.check("  select 1").safe());
        assertTrue(SqlSafetyChecker.check("WITH x AS (SELECT 1) SELECT * FROM x;").safe());
        assertTrue(SqlSafetyChecker.check("-- comment\nSELECT 1").safe());
    }

    @Test
    void rejectsWritesAndMultipleStatements() {
        assertFalse(SqlSafetyChecker.check("INSERT INTO t VALUES (1)").safe());
        assertFalse(SqlSafetyChecker.check("SELECT 1; DROP TABLE t").safe());
        assertFalse(SqlSafetyChecker.check("SELECT 1;\nDELETE FROM t").safe());
        assertFalse(SqlSafetyChecker.check("UPDATE t SET a = 1").safe());
        assertFalse(SqlSafetyChecker.check("").safe());
    }

    @Test
    void rejectsNonSelectStatements() {
        assertFalse(SqlSafetyChecker.check("SHOW TABLES").safe());
        assertFalse(SqlSafetyChecker.check("SET x = 1").safe());
        assertFalse(SqlSafetyChecker.check("CALL do_something()").safe());
    }
}
