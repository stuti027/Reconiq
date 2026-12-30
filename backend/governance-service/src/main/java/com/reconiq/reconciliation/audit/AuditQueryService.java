package com.reconiq.reconciliation.audit;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;

/** Server-side audit search. Does not load the full audit table into memory. */
@Service
public class AuditQueryService {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 25;
    public static final int MAX_SIZE = 100;

    private final AuditRecordRepository auditRecordRepository;

    public AuditQueryService(AuditRecordRepository auditRecordRepository) {
        this.auditRecordRepository = auditRecordRepository;
    }

    @Transactional(readOnly = true)
    public AuditPageResponse search(
            String from,
            String to,
            String eventType,
            String actor,
            String source,
            Integer page,
            Integer size) {
        int pageNumber = page == null ? DEFAULT_PAGE : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0) {
            throw new AuditQueryException("page must be 0 or more");
        }
        if (pageSize < 1 || pageSize > MAX_SIZE) {
            throw new AuditQueryException("size must be between 1 and " + MAX_SIZE);
        }

        Instant fromInstant = parseBound(from, false);
        Instant toInstant = parseBound(to, true);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new AuditQueryException("from must be before or equal to to");
        }

        Specification<AuditRecord> spec = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (fromInstant != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("occurredAt"), fromInstant));
            }
            if (toInstant != null) {
                predicates.add(builder.lessThan(root.get("occurredAt"), toInstant));
            }
            if (hasText(eventType)) {
                predicates.add(builder.equal(root.get("eventType"), eventType.trim()));
            }
            if (hasText(actor)) {
                predicates.add(builder.equal(root.get("actor"), actor.trim()));
            }
            if (hasText(source)) {
                predicates.add(builder.equal(root.get("source"), source.trim()));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageRequest = PageRequest.of(
                pageNumber,
                pageSize,
                Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id")));
        Page<AuditRecord> result = auditRecordRepository.findAll(spec, pageRequest);
        List<AuditRecordResponse> items = result.getContent().stream()
                .map(AuditRecordResponse::from)
                .toList();
        return new AuditPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    /**
     * Instant values: from is inclusive, to is exclusive.
     * Date-only from is the start of that UTC day, inclusive.
     * Date-only to includes the whole UTC day, so the exclusive bound is the next midnight.
     */
    static Instant parseBound(String value, boolean endOfDate) {
        if (!hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            // Try offset date-time, then a calendar date.
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ignored) {
            // Try a calendar date.
        }
        try {
            LocalDate date = LocalDate.parse(trimmed);
            if (endOfDate) {
                return date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            }
            return date.atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException exception) {
            throw new AuditQueryException("Invalid date/time: " + trimmed);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
