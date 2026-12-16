package com.finflow;

import com.finflow.config.AppProperties;
import com.finflow.service.MerchantInFlightLimiter;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D44: a lock wait that outlasts the connection timeout is refused at startup. */
class LockWaitConfigTest {

    @Test
    void lockWaitMustBeShorterThanTheConnectionTimeout() {
        var dataSource = new HikariDataSource();
        dataSource.setConnectionTimeout(30_000);
        var props = new AppProperties();

        for (Duration bad : new Duration[]{Duration.ZERO, Duration.ofSeconds(30)}) {
            props.getPayments().setLockWait(bad);
            assertThatThrownBy(() -> new MerchantInFlightLimiter(props, dataSource))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("connection timeout");
        }
    }
}
