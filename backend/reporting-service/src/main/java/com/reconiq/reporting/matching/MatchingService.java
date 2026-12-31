package com.reconiq.reporting.matching;

import static com.reconiq.reporting.common.UnavailableReason.NO_DATA_YET;
import static com.reconiq.reporting.common.UnavailableReason.SOURCE_NOT_READY;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.reconiq.reporting.common.Available;
import com.reconiq.reporting.common.KeyCount;
import com.reconiq.reporting.common.Rates;
import com.reconiq.reporting.common.SourceTables;
import com.reconiq.reporting.matching.MatchDtos.MatchResult;
import com.reconiq.reporting.matching.MatchDtos.MatchSummary;

/**
 * Match numbers for Pages 1 and 2. Match rate = transactions whose latest result is MATCHED or
 * MATCHED_WITH_DIFFERENCE, divided by all canonical transactions.
 */
@Service
public class MatchingService {

    private static final Set<String> MATCHED = Set.of("MATCHED", "MATCHED_WITH_DIFFERENCE");

    private final MatchResultsRepository repository;
    private final SourceTables tables;

    public MatchingService(MatchResultsRepository repository, SourceTables tables) {
        this.repository = repository;
        this.tables = tables;
    }

    public boolean isAvailable() {
        return tables.exists(SourceTables.MATCH_RESULTS);
    }

    /** transactions: the number of canonical rows, which the caller has already counted. */
    public Available<MatchSummary> summary(long transactions) {
        if (!isAvailable()) {
            return Available.unavailable(SOURCE_NOT_READY);
        }
        List<KeyCount> byStatus = repository.countByStatus();
        long withResult = byStatus.stream().mapToLong(KeyCount::count).sum();
        return Available.of(new MatchSummary(transactions, withResult, rate(byStatus, transactions), byStatus,
                repository.countMatchedByStrategy()));
    }

    /** Funnel stage: how many transactions are matched now. */
    public Available<Long> matchedTransactions() {
        return isAvailable() ? Available.of(matched(repository.countByStatus())) : Available.unavailable(SOURCE_NOT_READY);
    }

    public Available<Double> matchRate(long transactions) {
        return isAvailable() ? rate(repository.countByStatus(), transactions) : Available.unavailable(SOURCE_NOT_READY);
    }

    public Available<List<MatchResult>> forEvent(String eventId) {
        return isAvailable() ? Available.of(repository.forEvent(eventId)) : Available.unavailable(SOURCE_NOT_READY);
    }

    public Map<String, String> latestStatus(Collection<String> eventIds) {
        return isAvailable() ? repository.latestStatus(eventIds) : Map.of();
    }

    /** With no stored result at all, matching hasn't run yet, so the rate is unknown rather than 0%. */
    private static Available<Double> rate(List<KeyCount> byStatus, long transactions) {
        if (byStatus.isEmpty() || transactions == 0) {
            return Available.unavailable(NO_DATA_YET);
        }
        return Available.of(Rates.ratio(matched(byStatus), transactions));
    }

    private static long matched(List<KeyCount> byStatus) {
        return byStatus.stream().filter(s -> MATCHED.contains(s.key())).mapToLong(KeyCount::count).sum();
    }
}
