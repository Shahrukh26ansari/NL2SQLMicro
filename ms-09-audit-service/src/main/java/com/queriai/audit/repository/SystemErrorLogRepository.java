package com.queriai.audit.repository;

import com.queriai.audit.model.SystemErrorLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Repository
public interface SystemErrorLogRepository extends JpaRepository<SystemErrorLog, Long> {

    Page<SystemErrorLog> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<SystemErrorLog> findBySourceServiceOrderByCreatedAtDesc(
            String sourceService, Pageable pageable);

    @Modifying
    @Transactional
    @Query("DELETE FROM SystemErrorLog e WHERE e.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
