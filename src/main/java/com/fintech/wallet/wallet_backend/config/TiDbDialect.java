package com.fintech.wallet.wallet_backend.config;

import org.hibernate.dialect.MySQLDialect;
import org.hibernate.dialect.RowLockStrategy;
import org.hibernate.dialect.lock.PessimisticLockStyle;
import org.hibernate.dialect.lock.spi.ConnectionLockTimeoutStrategy;
import org.hibernate.dialect.lock.spi.LockTimeoutType;
import org.hibernate.dialect.lock.spi.LockingSupport;
import org.hibernate.dialect.lock.spi.OuterJoinLockingType;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;

import jakarta.persistence.Timeout;

/**
 * TiDB reports itself as MySQL 8, so Hibernate locks rows with
 * "FOR UPDATE OF alias". TiDB reads the alias as a table name and fails
 * ("Table 'fintech_wallet.w1_0' doesn't exist"). This keeps MySQL's locking rules
 * but writes a plain "FOR UPDATE"; every wallet query here locks one table anyway.
 */
public class TiDbDialect extends MySQLDialect {

    public TiDbDialect() {
        super();
    }

    public TiDbDialect(DialectResolutionInfo info) {
        super(info);
    }

    @Override
    public LockingSupport getLockingSupport() {
        return new PlainForUpdate(super.getLockingSupport());
    }

    private record PlainForUpdate(LockingSupport mysql) implements LockingSupport, LockingSupport.Metadata {

        @Override
        public Metadata getMetadata() {
            return this;
        }

        @Override
        public ConnectionLockTimeoutStrategy getConnectionLockTimeoutStrategy() {
            return mysql.getConnectionLockTimeoutStrategy();
        }

        @Override
        public RowLockStrategy getReadRowLockStrategy() {
            return RowLockStrategy.NONE;
        }

        @Override
        public RowLockStrategy getWriteRowLockStrategy() {
            return RowLockStrategy.NONE;
        }

        @Override
        public PessimisticLockStyle getPessimisticLockStyle() {
            return mysql.getMetadata().getPessimisticLockStyle();
        }

        @Override
        public LockTimeoutType getLockTimeoutType(Timeout timeout) {
            return mysql.getMetadata().getLockTimeoutType(timeout);
        }

        @Override
        public OuterJoinLockingType getOuterJoinLockingType() {
            return mysql.getMetadata().getOuterJoinLockingType();
        }

        @Override
        public boolean supportsForUpdate() {
            return mysql.getMetadata().supportsForUpdate();
        }

        @Override
        public boolean supportsWait() {
            return mysql.getMetadata().supportsWait();
        }

        @Override
        public boolean supportsNoWait() {
            return mysql.getMetadata().supportsNoWait();
        }

        @Override
        public boolean supportsSkipLocked() {
            return mysql.getMetadata().supportsSkipLocked();
        }
    }
}
