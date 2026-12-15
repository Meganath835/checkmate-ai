package com.checkmateai.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.auth.AuthService.Account;
import com.checkmateai.common.error.ApiException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuthController {

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = AuthService.MIN_PASSWORD, max = AuthService.MAX_PASSWORD_BYTES) String password,
            @NotBlank @Size(max = 80) String displayName) {

        /** Pasted emails often carry stray spaces; trim before the format check. */
        public RegisterRequest {
            email = email == null ? null : email.trim();
        }
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {

        public LoginRequest {
            email = email == null ? null : email.trim();
        }
    }

    public record CsrfResponse(String headerName, String token) {
    }

    private final AuthService auth;
    private final CsrfTokenRepository csrfTokens;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

    public AuthController(AuthService auth, CsrfTokenRepository csrfTokens) {
        this.auth = auth;
        this.csrfTokens = csrfTokens;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Account register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request, HttpServletResponse response) {
        AuthUser user = auth.register(body.email(), body.password(), body.displayName());
        startSession(user, request, response);
        return account(user);
    }

    @PostMapping("/login")
    public Account login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        AuthUser user = auth.login(body.email(), body.password());
        startSession(user, request, response);
        return account(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        holder.clearContext();
        csrfTokens.saveToken(null, request, response); // a fresh CSRF token for whoever logs in next
    }

    @GetMapping("/me")
    public Account me(@AuthenticationPrincipal AuthUser user) {
        if (user == null) {
            throw ApiException.unauthorized("UNAUTHENTICATED", "Log in to continue");
        }
        return account(user);
    }

    /** The CSRF token for the frontend to echo back. The same value is also in the XSRF-TOKEN cookie. */
    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    /**
     * Logs {@code user} in on this browser. The session id is changed (or a new session made) so an
     * id planted before login is useless afterwards, and the CSRF token is replaced for the same reason.
     */
    private void startSession(AuthUser user, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        } else {
            request.getSession(true);
        }
        SecurityContext context = holder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, AccountDetailsService.USER_ROLE));
        holder.setContext(context);
        contexts.saveContext(context, request, response);
        csrfTokens.saveToken(null, request, response);
    }

    private Account account(AuthUser user) {
        // The account can only be missing if it was deleted while this session was still open.
        return auth.account(user.userId())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Log in to continue"));
    }
}
