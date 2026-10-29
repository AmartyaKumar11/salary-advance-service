package com.example.salaryadvance.partner;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DisbursementAttemptRepository extends JpaRepository<DisbursementAttempt, Long> {

    long countByAdvanceId(Long advanceId);

    Optional<DisbursementAttempt> findByPartnerReference(String partnerReference);

    @Query("""
            select a from DisbursementAttempt a
            where a.advance.id = :advanceId
            order by a.attemptNo desc
            """)
    List<DisbursementAttempt> findByAdvanceIdOrderByAttemptNoDesc(@Param("advanceId") Long advanceId);

    default Optional<DisbursementAttempt> findLatest(Long advanceId) {
        List<DisbursementAttempt> list = findByAdvanceIdOrderByAttemptNoDesc(advanceId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }
}
