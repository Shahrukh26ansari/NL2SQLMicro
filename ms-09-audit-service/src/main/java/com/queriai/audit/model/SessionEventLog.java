package com.queriai.audit.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "session_event_log", indexes = {
    @Index(name = "idx_ses_user_id",    columnList = "user_id"),
    @Index(name = "idx_event_type",     columnList = "event_type"),
    @Index(name = "idx_ses_created_at", columnList = "created_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionEventLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_type", length = 32, nullable = false)
    private String eventType;

    @Column(name = "user_id", length = 128, nullable = false)
    private String userId;

    @Column(name = "session_id", length = 64)
    private String sessionId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
