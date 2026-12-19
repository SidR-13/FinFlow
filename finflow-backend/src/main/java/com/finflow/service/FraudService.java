package com.finflow.service;

import com.finflow.config.AppProperties;
import com.finflow.domain.repository.PaymentRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Scores a payment before it is authorized. This is a rule-based demo with two kinds of rule
 * (amount and velocity), not a fraud model: a score of 80 or more rejects the payment. Velocity is
 * counted in PostgreSQL, under a per-merchant advisory lock, so it must be called inside the
 * transaction that inserts the payment.
 */
@Service
@RequiredArgsConstructor
public class FraudService {

  // Thresholds
  private static final int VELOCITY_WINDOW_SECONDS = 60;
  private static final long VELOCITY_THRESHOLD = 5;
  private static final long VELOCITY_HIGH_THRESHOLD = 10;

  // Score contributions
  private static final int SCORE_HIGH_AMOUNT = 30;
  private static final int SCORE_VERY_HIGH_AMOUNT = 25; // additive
  private static final int SCORE_VELOCITY_EXCEEDED = 35;
  private static final int SCORE_VELOCITY_HIGH = 20; // additive
  private static final int AUTO_REJECT_THRESHOLD = 80;

  private final PaymentRepository paymentRepository;
  private final AppProperties props;

  public record FraudResult(int score, List<String> flags, boolean rejected) {}

  public FraudResult evaluate(UUID merchantId, long amountCents) {
    List<String> flags = new ArrayList<>();
    int score = 0;

    // Rule 1: high-value transaction
    if (amountCents >= props.getFraud().getFlagAmountCents()) {
      score += SCORE_HIGH_AMOUNT;
      flags.add("HIGH_AMOUNT");
    }
    boolean overRejectAmount = amountCents >= props.getFraud().getRejectAmountCents();
    if (overRejectAmount) {
      score += SCORE_VERY_HIGH_AMOUNT;
      flags.add("VERY_HIGH_AMOUNT");
    }

    // Rule 2: velocity — too many payments in the last minute. The count includes failed payments:
    // it counts every payment row of the merchant.
    // Without the lock, simultaneous payments would not see each other's uncommitted rows.
    // Must be called inside the transaction that inserts the payment.
    paymentRepository.setLockTimeout(props.getPayments().getLockWait().toMillis() + "ms");
    paymentRepository.lockMerchantForVelocity(merchantId);
    Instant windowStart = Instant.now().minusSeconds(VELOCITY_WINDOW_SECONDS);
    long recentCount = paymentRepository.countRecentByMerchant(merchantId, windowStart);

    if (recentCount >= VELOCITY_HIGH_THRESHOLD) {
      score += SCORE_VELOCITY_EXCEEDED + SCORE_VELOCITY_HIGH;
      flags.add("VELOCITY_EXCEEDED");
      flags.add("VELOCITY_VERY_HIGH");
    } else if (recentCount >= VELOCITY_THRESHOLD) {
      score += SCORE_VELOCITY_EXCEEDED;
      flags.add("VELOCITY_EXCEEDED");
    }

    // The amount alone is enough to reject; keep "score >= 80 means rejected" true.
    if (overRejectAmount) {
      score = Math.max(score, AUTO_REJECT_THRESHOLD);
    }
    score = Math.min(score, 100);
    return new FraudResult(score, flags, score >= AUTO_REJECT_THRESHOLD);
  }
}
