package com.example.salaryadvance.auth;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IpHitWindowRepository extends JpaRepository<IpHitWindow, Long> {

    // Atomic increment; the unique key (client_ip, window_start) makes concurrent first hits collapse into one row.
    @Modifying
    @Query(value = "insert into auth_ip_hits (client_ip, window_start, hits) values (:ip, :windowStart, 1) "
            + "on duplicate key update hits = hits + 1", nativeQuery = true)
    void hit(@Param("ip") String ip, @Param("windowStart") Instant windowStart);

    @Query("select h.hits from IpHitWindow h where h.clientIp = :ip and h.windowStart = :windowStart")
    int hitsIn(@Param("ip") String ip, @Param("windowStart") Instant windowStart);

    @Modifying
    @Query("delete from IpHitWindow h where h.windowStart < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
