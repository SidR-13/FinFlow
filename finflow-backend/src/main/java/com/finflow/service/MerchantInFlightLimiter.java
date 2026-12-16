package com.finflow.service;

import com.finflow.config.AppProperties;
import com.finflow.exception.MerchantBusyException;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Caps how many database connections one merchant's payments can hold in this instance, so that a
 * merchant stuck on its velocity lock cannot starve the others. Waiting here costs no connection.
 * See docs/decisions/0005.
 */
@Component
public class MerchantInFlightLimiter {

    // One entry per merchant that has paid since startup.
    private final Map<UUID, Semaphore> permits = new ConcurrentHashMap<>();
    private final int maxInFlight;
    private final Duration permitWait;

    public MerchantInFlightLimiter(AppProperties props, DataSource dataSource) throws SQLException {
        this.maxInFlight = props.getPayments().getMaxInFlightPerMerchant();
        this.permitWait = props.getPayments().getPermitWait();
        Duration lockWait = props.getPayments().getLockWait();
        long connectionTimeout = dataSource.unwrap(HikariDataSource.class).getConnectionTimeout();
        // lock_timeout = 0 would mean "wait for ever".
        if (lockWait.toMillis() < 1 || lockWait.toMillis() >= connectionTimeout) {
            throw new IllegalStateException("app.payments.lock-wait (" + lockWait.toMillis()
                    + " ms) must be positive and shorter than the connection timeout (" + connectionTimeout + " ms)");
        }
    }

    public <T> T run(UUID merchantId, Supplier<T> work) {
        Semaphore semaphore = permits.computeIfAbsent(merchantId, id -> new Semaphore(maxInFlight, true));
        try {
            if (!semaphore.tryAcquire(permitWait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new MerchantBusyException(null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MerchantBusyException(e);
        }
        try {
            return work.get();
        } finally {
            semaphore.release();
        }
    }
}
