package com.example.salaryadvance.auth;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoginAttemptRepository extends JpaRepository<LoginAttempt, Long> {

    @Query("select a.attemptedAt from LoginAttempt a "
            + "where a.username = :username and a.clientIp = :ip and a.attemptedAt > :since order by a.attemptedAt")
    List<Instant> attemptTimesSince(
            @Param("username") String username, @Param("ip") String ip, @Param("since") Instant since);

    @Modifying
    @Query("delete from LoginAttempt a where a.username = :username and a.clientIp = :ip")
    int deleteForKey(@Param("username") String username, @Param("ip") String ip);

    @Modifying
    @Query("delete from LoginAttempt a where a.attemptedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);

    long countByUsername(String username);
}
