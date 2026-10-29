package com.example.salaryadvance.advance;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdvanceStatusHistoryRepository extends JpaRepository<AdvanceStatusHistory, Long> {

    @Query("""
            select h from AdvanceStatusHistory h
            where h.advance.id = :advanceId
            order by h.changedAt asc
            """)
    List<AdvanceStatusHistory> findByAdvanceIdOrderByChangedAtAsc(@Param("advanceId") Long advanceId);
}
