package com.tatkal.booking.common.config.db;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Routes JDBC connections to the PRIMARY (write) or REPLICA (read) pool based on
 * the current transaction's read-only flag. Requires a {@link
 * org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy} wrapper so
 * the connection is not acquired before @Transactional is evaluated.
 */
public class ReplicaRoutingDataSource extends AbstractRoutingDataSource {

    public enum DataSourceType {
        PRIMARY, REPLICA
    }

    @Override
    protected Object determineCurrentLookupKey() {
        boolean isReadOnly = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        return isReadOnly ? DataSourceType.REPLICA : DataSourceType.PRIMARY;
    }
}
