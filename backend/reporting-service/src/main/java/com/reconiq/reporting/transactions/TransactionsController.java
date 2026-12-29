package com.reconiq.reporting.transactions;

import java.time.Instant;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.PageResult;
import com.reconiq.reporting.common.UnavailableReason;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionDetail;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionRow;
import com.reconiq.reporting.transactions.TransactionDtos.TransactionStats;

/** Page 2 (Transactions & Reconciliation): contract 2.6-2.9. Open to every role. */
@RestController
@RequestMapping("/api/reporting")
public class TransactionsController {

    private final TransactionsService service;

    public TransactionsController(TransactionsService service) {
        this.service = service;
    }

    @GetMapping("/transactions/stats")
    public TransactionStats stats(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String merchant,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String q) {
        return service.stats(TransactionFilter.of(source, merchant, status, currency, from, to, q));
    }

    @GetMapping("/transactions")
    public PageResult<TransactionRow> list(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String merchant,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(TransactionFilter.of(source, merchant, status, currency, from, to, q),
                TransactionSort.parse(sort), PageParams.of(page, size));
    }

    @GetMapping("/transactions/{eventId}")
    public TransactionDetail detail(@PathVariable String eventId) {
        return service.detail(eventId);
    }

    /** Switched on in part 7.6.1, when Phase 3 stores its results. */
    @GetMapping("/reconciliation/summary")
    public Available<Object> reconciliationSummary() {
        return Available.unavailable(UnavailableReason.PHASE3_RESULTS_NOT_STORED);
    }
}
