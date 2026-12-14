package com.reconiq.reporting.common;

/**
 * Who is calling the current request. Endpoints depend only on this interface.
 *
 * AUTH_MODE=dev      -> DevHeaderCurrentUser (reads the X-Dev-User header).
 * AUTH_MODE=keycloak -> JwtCurrentUser (reads the verified Keycloak token).
 */
public interface CurrentUser {

    ReportingUser get();
}
