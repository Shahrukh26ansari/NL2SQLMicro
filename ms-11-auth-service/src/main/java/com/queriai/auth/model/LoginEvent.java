package com.queriai.auth.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "login_events")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class LoginEvent {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username",   nullable = false, length = 64)  private String username;
    @Column(name = "event_type", nullable = false, length = 32)  private String eventType;
    @Column(name = "ip_address", length = 64)                    private String ipAddress;
    @Column(name = "user_agent", length = 512)                   private String userAgent;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
