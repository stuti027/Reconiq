package com.reconiq.reconciliation.audit;

import com.reconiq.reconciliation.auth.AdminController;
import com.reconiq.reconciliation.auth.CurrentUserController;
import com.reconiq.reconciliation.security.SecurityConfig;
import com.reconiq.reconciliation.security.TokenRoles;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.support.ServletRequestHandledEvent;

import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {CurrentUserController.class, AdminController.class})
@Import({SecurityConfig.class, UserActionAuditListener.class, UserActionAuditListenerTest.OAuthTestConfig.class})
class UserActionAuditListenerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserActionAuditListener listener;

    @MockitoBean
    private AuditService auditService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatedGetIsNotRecorded() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .with(jwt().jwt(token -> token.subject("user-1"))))
                .andExpect(status().isOk());

        verify(auditService, never()).recordUserAction(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repeatedPollingDoesNotCreateAuditRecords() throws Exception {
        for (int i = 0; i < 120; i++) {
            mockMvc.perform(get("/api/auth/me")
                            .with(jwt().jwt(token -> token.subject("user-1"))))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/admin/access")
                            .with(jwt().jwt(token -> token.subject("admin-1"))
                                    .authorities(TokenRoles.fromRoleNames(List.of("ADMIN")))))
                    .andExpect(status().isOk());
        }

        verifyNoInteractions(auditService);
    }

    @Test
    void unauthenticatedApiCallIsNotRecorded() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(auditService);
    }

    @Test
    void approvalIsRecordedOnce() {
        authenticate("reviewer-1");
        listener.onRequestHandled(handled("POST", "/api/review/case-1/approve", 200));

        verify(auditService, times(1)).recordUserAction("reviewer-1", "APPROVE");
    }

    @Test
    void rejectReopenAndAutoResolveAreRecordedOnceEach() {
        authenticate("reviewer-1");
        listener.onRequestHandled(handled("POST", "/api/review/case-1/reject", 200));
        listener.onRequestHandled(handled("POST", "/api/review/case-1/reopen", 200));
        listener.onRequestHandled(handled("POST", "/api/review/case-1/auto-resolve", 200));

        verify(auditService, times(1)).recordUserAction("reviewer-1", "REJECT");
        verify(auditService, times(1)).recordUserAction("reviewer-1", "REOPEN");
        verify(auditService, times(1)).recordUserAction("reviewer-1", "AUTO_RESOLVE");
    }

    @Test
    void failedApprovalIsNotRecorded() {
        authenticate("reviewer-1");
        listener.onRequestHandled(handled("POST", "/api/review/case-1/approve", 403));

        verifyNoInteractions(auditService);
    }

    @Test
    void interactiveLoginIsRecordedOnce() {
        TestingAuthenticationToken authentication =
                new TestingAuthenticationToken("user-1", "n/a", "ROLE_REVIEWER");
        authentication.setAuthenticated(true);

        listener.onInteractiveLogin(new InteractiveAuthenticationSuccessEvent(authentication, getClass()));

        verify(auditService, times(1)).recordUserAction("user-1", "LOGIN");
    }

    @Test
    void adminMutationIsRecordedAsAdminAction() {
        authenticate("admin-1");
        listener.onRequestHandled(handled("POST", "/api/admin/settings", 200));

        verify(auditService, times(1)).recordUserAction("admin-1", "ADMIN_ACTION");
    }

    @Test
    void unknownSuccessfulNonGetApiRequestIsNotRecorded() {
        authenticate("user-1");
        listener.onRequestHandled(handled("POST", "/api/notes", 200));

        verifyNoInteractions(auditService);
    }

    @Test
    void systemEventPostIsNotRecordedAgain() {
        authenticate("user-1");
        listener.onRequestHandled(handled("POST", "/api/audit/system-events", 200));

        verifyNoInteractions(auditService);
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

    @TestConfiguration
    static class OAuthTestConfig {

        @Bean
        ClientRegistrationRepository clientRegistrationRepository() {
            ClientRegistration registration = ClientRegistration.withRegistrationId("reconiq")
                    .clientId("test-client")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri("http://127.0.0.1:9/oauth/authorize")
                    .tokenUri("http://127.0.0.1:9/oauth/token")
                    .userInfoUri("http://127.0.0.1:9/userinfo")
                    .jwkSetUri("http://127.0.0.1:9/jwks")
                    .issuerUri("http://127.0.0.1:9")
                    .scope("openid")
                    .build();
            return new InMemoryClientRegistrationRepository(registration);
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JWT decoding is not used in these tests");
            };
        }
    }
}
