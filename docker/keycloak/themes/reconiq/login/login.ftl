<#-- Based on keycloak.v2 login.ftl (Keycloak 26.8.2). Field names, the form action and realm options are unchanged. -->
<#import "template.ftl" as layout>
<#import "field.ftl" as field>
<#import "social-providers.ftl" as identityProviders>
<#import "passkeys.ftl" as passkeys>
<@layout.registrationLayout displayMessage=!messagesPerField.existsError('username','password') displayInfo=realm.password && realm.registrationAllowed && !registrationDisabled??; section>
    <#if section = "header">
        ${msg("loginAccountTitle")}
    <#elseif section = "form">
        <svg id="rq-scale" class="rq-scale" viewBox="0 0 64 40" width="64" height="40" aria-hidden="true">
            <path class="rq-scale-stand" d="M32 7v27M24 35h16"/>
            <g class="rq-scale-beam">
                <path d="M10 9h44"/>
                <g class="rq-scale-pan rq-scale-left"><path d="M10 9l-6 13h12zM3 22a7 4.5 0 0 0 14 0z"/></g>
                <g class="rq-scale-pan rq-scale-right"><path d="M54 9l-6 13h12zM47 22a7 4.5 0 0 0 14 0z"/></g>
            </g>
            <circle cx="32" cy="7" r="2.5"/>
        </svg>
        <div id="kc-form">
          <div id="kc-form-wrapper">
            <#if realm.password>
                <#assign loginError = messagesPerField.existsError('username','password')?then(messagesPerField.getFirstError('username','password'), '')>
                <form id="kc-form-login" class="rq-form" onsubmit="login.disabled = true; return true;" action="${url.loginAction}" method="post" novalidate="novalidate"
                      <#if loginError == msg("invalidUserMessage")>data-wrong-credentials</#if>>
                    <#if !usernameHidden??>
                        <div class="rq-field">
                            <label for="username"><#if !realm.loginWithEmailAllowed>${msg("username")}<#elseif !realm.registrationEmailAsUsername>${msg("usernameOrEmail")}<#else>${msg("email")}</#if></label>
                            <input id="username" class="rq-input" name="username" value="${login.username!''}" type="text" autofocus dir="ltr"
                                   placeholder="<#if !realm.loginWithEmailAllowed>${msg("username")}<#elseif !realm.registrationEmailAsUsername>${msg("usernameOrEmail")}<#else>${msg("email")}</#if>"
                                   autocomplete="${(enableWebAuthnConditionalUI?has_content)?then('username webauthn', 'username')}"
                                   <#if loginError?has_content>aria-invalid="true" aria-describedby="input-error"</#if>>
                        </div>
                    </#if>

                    <div class="rq-field">
                        <label for="password">${msg("password")}</label>
                        <div class="rq-password">
                            <input id="password" class="rq-input" name="password" type="password" dir="ltr" placeholder="${msg("password")}" autocomplete="current-password" <#if usernameHidden??>autofocus</#if>
                                   <#if loginError?has_content>aria-invalid="true" aria-describedby="input-error"</#if>>
                        </div>
                    </div>

                    <#if loginError?has_content>
                        <p id="input-error" class="rq-error" role="alert">${kcSanitize(loginError)?no_esc}</p>
                    </#if>

                    <#if realm.rememberMe && !usernameHidden??>
                        <@field.checkbox name="rememberMe" label=msg("rememberMe") value=login.rememberMe?? />
                    </#if>
                    <#if realm.resetPasswordAllowed>
                        <a href="${url.loginResetCredentialsUrl}">${msg("doForgotPassword")}</a>
                    </#if>

                    <input type="hidden" id="id-hidden-input" name="credentialId" <#if auth.selectedCredential?has_content>value="${auth.selectedCredential}"</#if>/>
                    <button id="kc-login" class="rq-button" name="login" type="submit">
                        <span class="rq-button-label">${msg("doLogIn")}</span>
                        <span class="rq-entries" aria-hidden="true">
                            <#list 1..2 as column>
                                <span class="rq-column"><#list 1..3 as entry><span class="rq-entry"><i></i><b>✓</b></span></#list></span>
                            </#list>
                        </span>
                    </button>
                </form>
            </#if>
          </div>
        </div>
        <@passkeys.conditionalUIData />
    <#elseif section = "socialProviders" >
        <#if realm.password && social.providers?? && social.providers?has_content>
            <@identityProviders.show social=social/>
        </#if>
    <#elseif section = "info" >
        <#if realm.password && realm.registrationAllowed && !registrationDisabled??>
            <div id="kc-registration-container">
                <div id="kc-registration">
                    <span>${msg("noAccount")} <a href="${url.registrationUrl}">${msg("doRegister")}</a></span>
                </div>
            </div>
        </#if>
    </#if>
</@layout.registrationLayout>
