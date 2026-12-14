package com.reconiq.reporting.investigations;

import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.reconiq.reporting.common.BadRequestException;
import com.reconiq.reporting.common.NotFoundException;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;

/** Contract 3.1-3.3. */
@RestController
public class InvestigationsController {

    /** Case status values named by the contract. Phase 4 does not currently write FAILED. */
    private static final Set<String> STATUSES = Set.of(
            "RECEIVED", "IN_PROGRESS", "AWAITING_DELIVERY", "DELIVERED", "FAILED");
    private static final Set<String> RESULTS = Set.of("RESOLVED", "LOW_CONFIDENCE", "FAILED");
    private static final Set<String> SOURCE_PHASES = Set.of("PHASE_3", "PHASE_6");

    private final InvestigationRepository investigations;

    public InvestigationsController(InvestigationRepository investigations) {
        this.investigations = investigations;
    }

    @GetMapping("/api/reporting/investigations/stats")
    public InvestigationStats stats() {
        return investigations.stats();
    }

    @GetMapping("/api/reporting/investigations")
    public PageResult<InvestigationListItem> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String sourcePhase,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        PageParams params = PageParams.of(page, size);
        requireAllowed(status, STATUSES, "status");
        requireAllowed(result, RESULTS, "result");
        requireAllowed(sourcePhase, SOURCE_PHASES, "sourcePhase");
        return investigations.list(status, result, sourcePhase, params);
    }

    @GetMapping("/api/reporting/investigations/{caseId}")
    public InvestigationDetail detail(@PathVariable String caseId) {
        return investigations.find(caseId)
                .orElseThrow(() -> new NotFoundException("No investigation for case id: " + caseId));
    }

    private static void requireAllowed(String value, Set<String> allowed, String name) {
        if (value == null) {
            return;
        }
        if (!allowed.contains(value)) {
            throw new BadRequestException("Unknown " + name + ": " + value);
        }
    }
}
