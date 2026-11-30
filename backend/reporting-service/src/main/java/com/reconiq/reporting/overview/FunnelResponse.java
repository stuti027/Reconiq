package com.reconiq.reporting.overview;

import java.util.List;

import com.reconiq.reporting.common.Available;

/** Contract 2.3: GET /api/reporting/funnel. Stages in pipeline order. */
public record FunnelResponse(List<Stage> stages) {

    public record Stage(String key, String label, Available<Long> count) {
    }
}
