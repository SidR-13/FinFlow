package com.finflow.domain.repository;

import com.finflow.domain.entity.Refund;
import com.finflow.domain.enums.RefundStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database access for refunds. */
public interface RefundRepository extends JpaRepository<Refund, UUID> {

  List<Refund> findByPaymentId(UUID paymentId);

  // Total refunded so far for a payment — used to check partial refund limit.
  // Uses a parameter (not a JPQL literal) so @JdbcType(PostgreSQLEnumJdbcType) handles the cast.
  @Query(
      "SELECT COALESCE(SUM(r.amount), 0) FROM Refund r WHERE r.paymentId = :paymentId AND r.status = :status")
  long sumSucceededByPaymentId(
      @Param("paymentId") UUID paymentId, @Param("status") RefundStatus status);
}
