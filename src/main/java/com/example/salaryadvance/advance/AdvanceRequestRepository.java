package com.example.salaryadvance.advance;

import com.example.salaryadvance.report.dto.EmployerSummary;
import com.example.salaryadvance.report.dto.FrequentRequester;
import java.math.BigDecimal;
import java.time.Instant;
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

    @Query("""
            select a from AdvanceRequest a
            join fetch a.employee e
            where e.employer.id = :employerId and a.status = :status
            """)
    List<AdvanceRequest> findByEmployerIdAndStatus(
            @Param("employerId") Long employerId, @Param("status") AdvanceStatus status);

    // JOIN + GROUP BY: aggregate advances per employer id.
    @Query("""
            select new com.example.salaryadvance.report.dto.EmployerSummary(
                emp.id,
                emp.name,
                count(a),
                coalesce(sum(a.amount), 0),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.REQUESTED then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.APPROVED then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.REJECTED then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.DISBURSEMENT_PENDING then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.DISBURSEMENT_FAILED then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.DISBURSED then 1 else 0 end),
                sum(case when a.status = com.example.salaryadvance.advance.AdvanceStatus.REPAID then 1 else 0 end)
            )
            from AdvanceRequest a join a.employee e join e.employer emp
            group by emp.id, emp.name
            order by emp.id
            """)
    List<EmployerSummary> summarizeByEmployer();

    // HAVING: keep only employees whose recent request count meets the threshold.
    @Query("""
            select new com.example.salaryadvance.report.dto.FrequentRequester(
                e.id, e.fullName, emp.id, emp.name, count(a)
            )
            from AdvanceRequest a join a.employee e join e.employer emp
            where a.requestedAt >= :since
            group by e.id, e.fullName, emp.id, emp.name
            having count(a) >= :minRequests
            order by count(a) desc, e.id asc
            """)
    List<FrequentRequester> findFrequentRequesters(
            @Param("since") Instant since, @Param("minRequests") long minRequests);
}
