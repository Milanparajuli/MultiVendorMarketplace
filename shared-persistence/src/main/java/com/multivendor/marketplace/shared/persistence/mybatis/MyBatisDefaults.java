package com.multivendor.marketplace.shared.persistence.mybatis;

import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.boot.autoconfigure.ConfigurationCustomizer;

import java.util.UUID;

/**
 * Platform-wide MyBatis settings. MyBatis is used for reads (listings, search, reports); writes go through JPA.
 * Both run in the same Spring-managed transaction and connection.
 */
public class MyBatisDefaults implements ConfigurationCustomizer {

    /** Seconds before a statement is cancelled, so a runaway query cannot hold a connection forever. */
    static final int STATEMENT_TIMEOUT_SECONDS = 10;
    /** Rows fetched per round trip; large results stream instead of loading at once. */
    static final int FETCH_SIZE = 200;

    @Override
    public void customize(Configuration configuration) {
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setArgNameBasedConstructorAutoMapping(true);
        configuration.setDefaultStatementTimeout(STATEMENT_TIMEOUT_SECONDS);
        configuration.setDefaultFetchSize(FETCH_SIZE);
        configuration.setCacheEnabled(false);
        configuration.setLocalCacheScope(org.apache.ibatis.session.LocalCacheScope.STATEMENT);
        configuration.getTypeHandlerRegistry().register(UUID.class, new UuidTypeHandler());
    }
}
