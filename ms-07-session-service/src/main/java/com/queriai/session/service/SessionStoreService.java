package com.queriai.session.service;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.queriai.session.config.SessionProperties;
import com.queriai.session.kafka.SessionEventProducer;
import com.queriai.session.model.SessionDto;
import com.queriai.session.model.UserSession;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * SessionStoreService — all session CRUD operations.
 *
 * Session lifecycle:
 *   CREATE  → getOrCreate(userId) → first request from a user
 *   READ    → get(userId)         → Orchestrator fetches context before processing
 *   UPDATE  → updatePreferences() / appendHistory() / touchActivity()
 *   DELETE  → invalidate(userId)  → explicit logout or admin action
 *   EXPIRE  → Hazelcast TTL fires after maxIdleSeconds of no activity
 *
 * All writes use map.put(key, value, ttl, SECONDS) to reset the idle TTL
 * on every update, so an active user's session never expires mid-use.
 *
 * Thread safety:
 *   Hazelcast IMap operations are thread-safe by design.
 *   No additional locking needed — Hazelcast handles concurrent writes
 *   via its partition-level locking.
 *
 * getOrCreate semantics:
 *   If no session exists for a userId, a fresh one is created with
 *   sensible defaults (AUTO provider, MYSQL database, empty history).
 *   This means callers never need to handle "session not found" as an
 *   error — they always get a valid session back.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionStoreService {

    private final HazelcastInstance  hz;
    private final SessionProperties  props;
    private final SessionEventProducer eventProducer;
    private final MeterRegistry      meterRegistry;

    // ── GET OR CREATE ─────────────────────────────────────────────────────────

    /**
     * Returns the session for userId, creating a fresh one if none exists.
     * This is the primary entry point for all callers.
     */
    public UserSession getOrCreate(String userId) {
        IMap<String, UserSession> map = sessionMap();
        UserSession existing = map.get(userId);

        if (existing != null) {
            meterRegistry.counter("session.operations", "type", "hit").increment();
            log.debug("Session HIT | userId={} | queries={}", userId, existing.getQueryCount());
            return existing;
        }

        // Create new session
        UserSession fresh = UserSession.builder()
                .userId(userId)
                .sessionId(UUID.randomUUID().toString())
                .selectedAiProvider("AUTO")
                .selectedDatabase("MYSQL")
                .preferredPageSize(25)
                .queryHistory(new ArrayList<>())
                .createdAt(Instant.now())
                .lastActivityAt(Instant.now())
                .queryCount(0)
                .build();

        map.put(userId, fresh, ttlSeconds(), TimeUnit.SECONDS);

        meterRegistry.counter("session.operations", "type", "created").increment();
        eventProducer.publishCreated(userId, fresh.getSessionId());
        log.info("Session CREATED | userId={} | sessionId={}", userId, fresh.getSessionId());

        return fresh;
    }

    /**
     * Returns the session if it exists, empty Optional if not.
     * Used for context lookups where non-existence is meaningful.
     */
    public Optional<UserSession> get(String userId) {
        return Optional.ofNullable(sessionMap().get(userId));
    }

    // ── UPDATE PREFERENCES ────────────────────────────────────────────────────

    /**
     * Updates user's AI provider and/or database preference.
     * Resets the session TTL on write.
     */
    public UserSession updatePreferences(String userId,
                                          SessionDto.UpdatePreferencesRequest req) {
        UserSession session = getOrCreate(userId);

        if (req.getSelectedAiProvider() != null)
            session.setSelectedAiProvider(req.getSelectedAiProvider());
        if (req.getSelectedDatabase() != null)
            session.setSelectedDatabase(req.getSelectedDatabase());
        if (req.getPreferredPageSize() != null)
            session.setPreferredPageSize(req.getPreferredPageSize());

        session.setLastActivityAt(Instant.now());

        sessionMap().put(userId, session, ttlSeconds(), TimeUnit.SECONDS);

        log.debug("Session UPDATED preferences | userId={} | provider={} | db={}",
                userId, session.getSelectedAiProvider(), session.getSelectedDatabase());

        return session;
    }

    // ── APPEND HISTORY ────────────────────────────────────────────────────────

    /**
     * Appends a query to the session's rolling history.
     * Caps history at maxHistoryEntries (oldest dropped first).
     * Also updates lastQuery and queryCount.
     */
    public UserSession appendHistory(String userId,
                                      SessionDto.AppendHistoryRequest req) {
        UserSession session = getOrCreate(userId);

        // Build history entry
        UserSession.QueryHistoryEntry entry = UserSession.QueryHistoryEntry.builder()
                .requestId(req.getRequestId())
                .question(req.getQuestion())
                .aiProvider(req.getAiProvider())
                .database(req.getDatabase())
                .success(req.isSuccess())
                .rowCount(req.getRowCount())
                .executionTimeMs(req.getExecutionTimeMs())
                .timestamp(Instant.now())
                .build();

        // Prepend (newest first), cap at max
        var history = new ArrayList<UserSession.QueryHistoryEntry>();
        history.add(entry);
        history.addAll(session.getQueryHistory());
        if (history.size() > props.getMaxHistoryEntries()) {
            history = new ArrayList<>(history.subList(0, props.getMaxHistoryEntries()));
        }

        session.setQueryHistory(history);
        session.setLastQuery(req.getQuestion());
        session.setQueryCount(session.getQueryCount() + 1);
        session.setLastActivityAt(Instant.now());

        sessionMap().put(userId, session, ttlSeconds(), TimeUnit.SECONDS);

        meterRegistry.counter("session.queries",
                "aiProvider", req.getAiProvider(),
                "database",   req.getDatabase(),
                "success",    String.valueOf(req.isSuccess())).increment();

        log.debug("Session HISTORY appended | userId={} | total={}",
                userId, session.getQueryCount());

        return session;
    }

    // ── TOUCH ─────────────────────────────────────────────────────────────────

    /**
     * Resets the session TTL without modifying any data.
     * Called by the Orchestrator at the start of each request to keep
     * sessions alive for active users.
     */
    public void touch(String userId) {
        IMap<String, UserSession> map = sessionMap();
        UserSession session = map.get(userId);
        if (session != null) {
            session.setLastActivityAt(Instant.now());
            map.put(userId, session, ttlSeconds(), TimeUnit.SECONDS);
        }
    }

    // ── INVALIDATE ────────────────────────────────────────────────────────────

    /**
     * Explicitly invalidates (deletes) a session.
     * Called on logout or admin-forced session termination.
     */
    public boolean invalidate(String userId) {
        UserSession removed = sessionMap().remove(userId);
        if (removed != null) {
            meterRegistry.counter("session.operations", "type", "invalidated").increment();
            eventProducer.publishInvalidated(userId, removed.getSessionId());
            log.info("Session INVALIDATED | userId={}", userId);
        }
        return removed != null;
    }

    // ── STATS ─────────────────────────────────────────────────────────────────

    public long activeSessionCount() {
        return sessionMap().size();
    }

    public long localOwnedSessionCount() {
        return sessionMap().getLocalMapStats().getOwnedEntryCount();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private IMap<String, UserSession> sessionMap() {
        return hz.getMap(props.getHazelcast().getMapName());
    }

    private long ttlSeconds() {
        return (long) props.getTtlMinutes() * 60;
    }
}
