package com.reconiq.reconciliation.audit;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.support.ServletRequestHandledEvent;

@Service
public class UserActionAuditListener {

    private final AuditService auditService;

    public UserActionAuditListener(AuditService auditService) {
        this.auditService = auditService;
    }

    @EventListener
    public void onRequestHandled(ServletRequestHandledEvent event) {
        String action = meaningfulAction(event.getMethod(), event.getRequestUrl(), event.getStatusCode());
        if (action == null) {
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return;
        }
        if ("anonymousUser".equals(authentication.getName())) {
            return;
        }

        auditService.recordUserAction(authentication.getName(), action);
    }

    @EventListener
    public void onInteractiveLogin(InteractiveAuthenticationSuccessEvent event) {
        Authentication authentication = event.getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return;
        }
        if ("anonymousUser".equals(authentication.getName())) {
            return;
        }
        auditService.recordUserAction(authentication.getName(), "LOGIN");
    }

    static String meaningfulAction(String method, String url, int statusCode) {
        if (method == null || url == null) {
            return null;
        }
        if (statusCode >= 400) {
            return null;
        }

        String verb = method.toUpperCase();
        if ("GET".equals(verb) || "HEAD".equals(verb) || "OPTIONS".equals(verb)) {
            return null;
        }

        String path = url;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        String lower = path.toLowerCase();

        // The system-event endpoint already persists its own audit record.
        if (lower.contains("/api/audit/system-events")) {
            return null;
        }
        // Verification must not create audit records as a side effect.
        if (lower.contains("/api/admin/audit/verify")) {
            return null;
        }
        if (hasSegment(lower, "approve")) {
            return "APPROVE";
        }
        if (hasSegment(lower, "reject")) {
            return "REJECT";
        }
        if (hasSegment(lower, "reopen")) {
            return "REOPEN";
        }
        if (hasSegment(lower, "auto-resolve") || hasSegment(lower, "auto_resolve")) {
            return "AUTO_RESOLVE";
        }
        if (lower.contains("/api/admin/")) {
            return "ADMIN_ACTION";
        }
        return null;
    }

    private static boolean hasSegment(String path, String segment) {
        for (String part : path.split("/")) {
            if (segment.equals(part)) {
                return true;
            }
        }
        return false;
    }
}
