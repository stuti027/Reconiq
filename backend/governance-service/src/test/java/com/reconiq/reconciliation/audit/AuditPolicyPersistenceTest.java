package com.reconiq.reconciliation.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.support.ServletRequestHandledEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest
@Import({AuditService.class, AuditVerifyService.class, AuditRecordSigner.class, AuditCheckpointStore.class})
class AuditPolicyPersistenceTest {

    @Autowired
    private AuditService auditService;

    @Autowired
    private AuditRecordRepository auditRecordRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void pollingPersistsNothingAndApprovalPersistsOnce() {
        UserActionAuditListener listener = new UserActionAuditListener(auditService);
        authenticate("reviewer-1");

        for (int i = 0; i < 120; i++) {
            listener.onRequestHandled(handled("GET", "/api/auth/me", 200));
            listener.onRequestHandled(handled("GET", "/api/admin/access", 200));
        }
        assertEquals(0, auditRecordRepository.count());

        listener.onRequestHandled(handled("POST", "/api/review/case-1/approve", 200));
        assertEquals(1, auditRecordRepository.count());
        assertEquals("APPROVE", auditRecordRepository.findAll().get(0).getAction());
        assertEquals("USER", auditRecordRepository.findAll().get(0).getEventType());
        assertEquals("reviewer-1", auditRecordRepository.findAll().get(0).getActor());
    }

    @Test
    void loginPersistsOneRecord() {
        UserActionAuditListener listener = new UserActionAuditListener(auditService);
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken("user-1", "n/a", "ROLE_REVIEWER");
        authentication.setAuthenticated(true);

        listener.onInteractiveLogin(new InteractiveAuthenticationSuccessEvent(authentication, getClass()));

        assertEquals(1, auditRecordRepository.count());
        assertEquals("LOGIN", auditRecordRepository.findAll().get(0).getAction());
    }

    private static void authenticate(String name) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken(name, "n/a", "ROLE_REVIEWER");
        authentication.setAuthenticated(true);
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static ServletRequestHandledEvent handled(String method, String url, int status) {
        return new ServletRequestHandledEvent(
                new Object(),
                url,
                "127.0.0.1",
                method,
                "dispatcherServlet",
                "session-1",
                "user-1",
                4L,
                null,
                status);
    }
}
