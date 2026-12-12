package com.reconiq.reporting.review;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.reconiq.reporting.common.CurrentUser;
import com.reconiq.reporting.common.ForbiddenException;
import com.reconiq.reporting.common.PageParams;
import com.reconiq.reporting.common.ReportingUser;
import com.reconiq.reporting.common.Role;

/** Contract 3.5-3.7. Reviewer identity always comes from CurrentUser. */
@RestController
public class ReviewController {

    private final ReviewService reviews;
    private final CurrentUser currentUser;

    public ReviewController(ReviewService reviews, CurrentUser currentUser) {
        this.reviews = reviews;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/reporting/review/queue")
    public Object queue(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        requireQueueViewer();
        return reviews.queue(PageParams.of(page, size));
    }

    @GetMapping("/api/reporting/review/{caseId}/history")
    public JsonNode history(@PathVariable String caseId) {
        requireQueueViewer();
        return reviews.history(caseId);
    }

    @PostMapping("/api/reporting/review/{caseId}/approve")
    public JsonNode approve(@PathVariable String caseId, @RequestBody(required = false) JsonNode body) {
        ReportingUser user = requireReviewer();
        return reviews.approve(caseId, user.name(), body);
    }

    @PostMapping("/api/reporting/review/{caseId}/reject")
    public JsonNode reject(@PathVariable String caseId, @RequestBody(required = false) JsonNode body) {
        ReportingUser user = requireReviewer();
        return reviews.reject(caseId, user.name(), body);
    }

    @PostMapping("/api/reporting/review/{caseId}/reopen")
    public JsonNode reopen(@PathVariable String caseId, @RequestBody(required = false) JsonNode body) {
        ReportingUser user = requireReviewer();
        return reviews.reopen(caseId, user.name(), body);
    }

    private void requireQueueViewer() {
        Role role = currentUser.get().role();
        if (role != Role.REVIEWER && role != Role.ADMIN) {
            throw new ForbiddenException("Role not allowed");
        }
    }

    private ReportingUser requireReviewer() {
        ReportingUser user = currentUser.get();
        if (user.role() != Role.REVIEWER) {
            throw new ForbiddenException("Role not allowed");
        }
        return user;
    }
}
