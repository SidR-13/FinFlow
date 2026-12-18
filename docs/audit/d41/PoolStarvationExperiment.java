package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/**
 * Experiment, not part of the suite (copy into src/test/java/com/finflow to run). Can requests that
 * wait on one merchant's advisory lock use up the connection pool and stall other merchants?
 * A second database session holds the lock for merchant A, standing in for a slow holder.
 */
class PoolStarvationExperiment extends IntegrationTest {

    @Test
    void otherMerchantWhileRequestsWaitOnOneMerchantsLock() throws Exception {
        for (int waiters : new int[] {0, 9, 10, 30}) {
            for (int holdSeconds : new int[] {5}) {
                measure(waiters, holdSeconds);
            }
        }
        measure(10, 35);
    }

    private void measure(int waiters, int holdSeconds) throws Exception {
        var a = api.newMerchant();
        var b = api.newMerchant();
        var executor = Executors.newCachedThreadPool();
        try (var holder = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            holder.setAutoCommit(false);
            holder.createStatement().execute(
                    "SELECT pg_advisory_xact_lock(hashtextextended('" + a.id() + "', 0))");

            var forA = new ArrayList<CompletableFuture<Integer>>();
            for (int i = 0; i < waiters; i++) {
                forA.add(CompletableFuture.supplyAsync(
                        () -> api.pay(a, 1_000, UUID.randomUUID().toString()).status(), executor));
            }
            Thread.sleep(1_000);
            // Ask on the holder's own connection: the application's pool may be empty by now.
            var rs = holder.createStatement().executeQuery(
                    "SELECT COUNT(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted");
            rs.next();
            long waiting = rs.getLong(1);

            long start = System.nanoTime();
            var forB = CompletableFuture.supplyAsync(
                    () -> api.pay(b, 1_000, UUID.randomUUID().toString()), executor);
            var releaser = CompletableFuture.runAsync(() -> {
                try {
                    Thread.sleep((holdSeconds - 1) * 1_000L);
                    holder.commit();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, executor);
            ApiClient.Response other = forB.get();
            long millis = (System.nanoTime() - start) / 1_000_000;
            releaser.get();
            var statuses = forA.stream().map(CompletableFuture::join)
                    .collect(java.util.stream.Collectors.groupingBy(s -> s, java.util.stream.Collectors.counting()));
            System.out.println("MEASURE waiters_for_A=" + waiters + " blocked_in_db=" + waiting
                    + " lock_held=" + holdSeconds + "s -> merchant_B status=" + other.status() + " in " + millis
                    + " ms; merchant_A statuses=" + statuses);
        } finally {
            executor.shutdownNow();
        }
    }
}
