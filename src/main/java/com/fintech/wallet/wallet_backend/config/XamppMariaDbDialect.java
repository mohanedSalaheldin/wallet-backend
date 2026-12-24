package com.fintech.wallet.wallet_backend.config;

import org.hibernate.dialect.MariaDBDialect;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;

/**
 * MariaDB 10.4 (bundled with XAMPP) does not support "ALTER TABLE IF EXISTS".
 * Without this override Hibernate silently fails to create the unique and foreign
 * key constraints, including the one that protects the Idempotency-Key.
 */
public class XamppMariaDbDialect extends MariaDBDialect {

    /** Used when the database cannot be reached at startup. */
    public XamppMariaDbDialect() {
        super();
    }

    public XamppMariaDbDialect(DialectResolutionInfo info) {
        super(info);
    }

    @Override
    public boolean supportsIfExistsAfterAlterTable() {
        return false;
    }
}
