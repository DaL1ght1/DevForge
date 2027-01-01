package com.example.devforge.demo;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DemoUsageRepository extends JpaRepository<DemoUsage, UUID> {

  long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

  Optional<DemoUsage> findFirstByUserIdAndCreatedAtAfterOrderByCreatedAtAsc(
      UUID userId, Instant since);

  @Modifying
  @Query("delete from DemoUsage u where u.createdAt < :before")
  int deleteOlderThan(@Param("before") Instant before);
}
