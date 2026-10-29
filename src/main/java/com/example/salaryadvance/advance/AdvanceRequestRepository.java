package com.example.salaryadvance.advance;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdvanceRequestRepository extends JpaRepository<AdvanceRequest, Long> {

    Optional<AdvanceRequest> findByEmployeeIdAndIdempotencyKey(Long employeeId, String idempotencyKey);

    @Query("""
            select coalesce(sum(a.amount), 0)
            from AdvanceRequest a
            where a.employee.id = :employeeId
              and a.status in :statuses
            """)
    BigDecimal sumAmountByEmployeeIdAndStatusIn(
            @Param("employeeId") Long employeeId,
            @Param("statuses") Collection<AdvanceStatus> statuses);

    Page<AdvanceRequest> findByEmployeeId(Long employeeId, Pageable pageable);

    @Query("""
            select a from AdvanceRequest a
            where (:status is null or a.status = :status)
              and (:employeeId is null or a.employee.id = :employeeId)
            """)
    Page<AdvanceRequest> searchForAdmin(
            @Param("status") AdvanceStatus status,
            @Param("employeeId") Long employeeId,
            Pageable pageable);

    @Query("select a from AdvanceRequest a join fetch a.employee where a.id = :id")
    Optional<AdvanceRequest> findByIdWithEmployee(@Param("id") Long id);

    List<AdvanceRequest> findByEmployeeIdOrderByRequestedAtDesc(Long employeeId);
}
