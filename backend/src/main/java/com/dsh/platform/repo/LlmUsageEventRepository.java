package com.dsh.platform.repo;

import com.dsh.platform.domain.LlmUsageEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface LlmUsageEventRepository extends JpaRepository<LlmUsageEventEntity, UUID> {

    @Query("""
            select e.usageDate,
                   sum(e.inputTokens),
                   sum(e.outputTokens),
                   sum(e.cacheReadInputTokens),
                   sum(e.cacheCreationInputTokens),
                   count(e.requestId)
            from LlmUsageEventEntity e
            where e.userId = :userId and e.usageDate between :from and :to
            group by e.usageDate
            order by e.usageDate
            """)
    List<Object[]> aggregateByUserAndDate(@Param("userId") UUID userId,
                                          @Param("from") LocalDate from,
                                          @Param("to") LocalDate to);

    @Query("""
            select e.userId,
                   sum(e.inputTokens + e.outputTokens
                       + e.cacheReadInputTokens + e.cacheCreationInputTokens)
            from LlmUsageEventEntity e
            where e.usageDate >= :from
            group by e.userId
            """)
    List<Object[]> totalsByUserSince(@Param("from") LocalDate from);

    @Modifying
    @Transactional
    @Query("delete from LlmUsageEventEntity e where e.usageDate < :before")
    int deleteOlderThan(@Param("before") LocalDate before);
}
