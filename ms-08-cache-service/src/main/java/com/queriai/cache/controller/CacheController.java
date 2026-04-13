package com.queriai.cache.controller;

import com.queriai.cache.model.CacheEntry;
import com.queriai.cache.model.CacheRequest;
import com.queriai.cache.model.CacheKey;
import com.queriai.cache.service.CacheStoreService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

/**
 * Cache Service REST Controller
 *
 * All routes prefixed /api/cache (routed by API Gateway).
 *
 * ─────────────────────────────────────────────────────────────────────────
 * POST   /api/cache/lookup
 *   Smart lookup: compute key from question + metadata, return entry or miss.
 *   Called by: Orchestrator (primary cache check path)
 *
 * GET    /api/cache/{mapName}/{key}
 *   Direct key lookup. Called by services that already know their key.
 *
 * POST   /api/cache/{mapName}
 *   Store an entry. Called by: Orchestrator (after successful query)
 *
 * DELETE /api/cache/{mapName}/{key}
 *   Evict a single entry.
 *
 * DELETE /api/cache/{mapName}
 *   Flush entire map (admin/ops use only).
 *
 * GET    /api/cache/{mapName}/stats
 *   Map-level hit/miss/size statistics.
 *
 * GET    /api/cache/stats/all
 *   Stats for all three maps combined.
 *
 * POST   /api/cache/keys/query-result
 *   Compute and return the cache key for a query result.
 *   Used by callers that want to pre-check existence before computing result.
 * ─────────────────────────────────────────────────────────────────────────
 */
@Slf4j
@RestController
@RequestMapping("/api/cache")
@RequiredArgsConstructor
public class CacheController {

    private final CacheStoreService cacheService;

    // ── Smart lookup ──────────────────────────────────────────────────────────

    @PostMapping("/lookup")
    public ResponseEntity<CacheRequest.GetResponse> lookup(
            @RequestBody @Valid CacheRequest.LookupRequest req) {

        Optional<CacheEntry> entry = cacheService.lookup(req);

        return ResponseEntity.ok(entry
                .map(e -> CacheRequest.GetResponse.builder()
                        .hit(true)
                        .key(e.getKey())
                        .cacheMapName(e.getCacheMapName())
                        .payload(e.getPayload())
                        .rowCount(e.getRowCount())
                        .cachedAt(e.getCreatedAt().toString())
                        .hitCount(e.getHitCount())
                        .build())
                .orElseGet(() -> CacheRequest.GetResponse.builder()
                        .hit(false)
                        .key(cacheService.computeKey(req))
                        .cacheMapName(cacheService.mapNameFor(req.getCacheType()))
                        .build()));
    }

    // ── Direct key get ────────────────────────────────────────────────────────

    @GetMapping("/{mapName}/{key}")
    public ResponseEntity<CacheRequest.GetResponse> get(
            @PathVariable String mapName,
            @PathVariable String key) {

        Optional<CacheEntry> entry = cacheService.get(mapName, key);

        return ResponseEntity.ok(entry
                .map(e -> CacheRequest.GetResponse.builder()
                        .hit(true)
                        .key(key)
                        .cacheMapName(mapName)
                        .payload(e.getPayload())
                        .rowCount(e.getRowCount())
                        .cachedAt(e.getCreatedAt().toString())
                        .hitCount(e.getHitCount())
                        .build())
                .orElseGet(() -> CacheRequest.GetResponse.builder()
                        .hit(false).key(key).cacheMapName(mapName).build()));
    }

    // ── Put ───────────────────────────────────────────────────────────────────

    @PostMapping("/{mapName}")
    public ResponseEntity<Map<String, Object>> put(
            @PathVariable String mapName,
            @RequestBody @Valid CacheRequest.PutRequest req) {

        cacheService.put(mapName, req);

        return ResponseEntity.ok(Map.of(
                "stored",  true,
                "mapName", mapName,
                "key",     req.getKey()
        ));
    }

    // ── Evict single ──────────────────────────────────────────────────────────

    @DeleteMapping("/{mapName}/{key}")
    public ResponseEntity<Map<String, Object>> evict(
            @PathVariable String mapName,
            @PathVariable String key) {

        boolean removed = cacheService.evict(mapName, key);

        return ResponseEntity.ok(Map.of(
                "evicted", removed,
                "mapName", mapName,
                "key",     key
        ));
    }

    // ── Flush map ─────────────────────────────────────────────────────────────

    @DeleteMapping("/{mapName}")
    public ResponseEntity<Map<String, Object>> flushMap(
            @PathVariable String mapName) {

        int cleared = cacheService.flushMap(mapName);

        return ResponseEntity.ok(Map.of(
                "flushed", cleared,
                "mapName", mapName,
                "message", "Flushed " + cleared + " entries from " + mapName
        ));
    }

    // ── Stats ─────────────────────────────────────────────────────────────────

    @GetMapping("/{mapName}/stats")
    public ResponseEntity<CacheRequest.StatsResponse> stats(
            @PathVariable String mapName) {
        return ResponseEntity.ok(cacheService.stats(mapName));
    }

    @GetMapping("/stats/all")
    public ResponseEntity<Map<String, Object>> statsAll() {
        return ResponseEntity.ok(Map.of(
                "query-results",   cacheService.stats("query-results"),
                "ai-responses",    cacheService.stats("ai-responses"),
                "schema-metadata", cacheService.stats("schema-metadata")
        ));
    }

    // ── Key computation helper ────────────────────────────────────────────────

    @PostMapping("/keys/query-result")
    public ResponseEntity<Map<String, String>> computeQueryResultKey(
            @RequestParam String question,
            @RequestParam String dbType,
            @RequestParam String aiProvider) {

        String key = CacheKey.forQueryResult(question, dbType, aiProvider);
        return ResponseEntity.ok(Map.of(
                "key",        key,
                "mapName",    "query-results",
                "question",   question,
                "dbType",     dbType,
                "aiProvider", aiProvider
        ));
    }
}
