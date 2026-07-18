package com.docpilot.generator.service;

import com.docpilot.generator.model.GeneratedDoc;
import com.docpilot.generator.repository.GeneratedDocRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocStorageService {

    private final GeneratedDocRepository repository;
    private final StringRedisTemplate redisTemplate;

    private static final Duration CACHE_TTL = Duration.ofHours(24);

    public GeneratedDoc save(Long scanId, Long projectId, GeneratedDoc.DocType docType,
                             String html, String aiProvider, long generationTimeMs) {
        GeneratedDoc doc = GeneratedDoc.builder()
                .scanId(scanId)
                .projectId(projectId)
                .docType(docType)
                .htmlContent(html)
                .aiProvider(aiProvider)
                .generationTimeMs(generationTimeMs)
                .build();

        GeneratedDoc saved = repository.save(doc);

        String cacheKey = cacheKey(scanId, docType);
        try {
            redisTemplate.opsForValue().set(cacheKey, html, CACHE_TTL);
        } catch (Exception e) {
            log.warn("Redis cache write failed for {}: {}", cacheKey, e.getMessage());
        }

        log.info("Stored {} doc for scanId={} ({}ms, {})", docType, scanId, generationTimeMs, aiProvider);
        return saved;
    }

    public Optional<String> getCached(Long scanId, GeneratedDoc.DocType docType) {
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey(scanId, docType));
            if (cached != null) return Optional.of(cached);
        } catch (Exception e) {
            log.warn("Redis cache read failed: {}", e.getMessage());
        }
        return repository.findByScanIdAndDocType(scanId, docType)
                .map(GeneratedDoc::getHtmlContent);
    }

    private String cacheKey(Long scanId, GeneratedDoc.DocType docType) {
        return "docpilot:doc:" + scanId + ":" + docType.name().toLowerCase();
    }
}
