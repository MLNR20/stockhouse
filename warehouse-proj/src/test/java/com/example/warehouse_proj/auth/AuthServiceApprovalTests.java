package com.example.warehouse_proj.auth;

import com.example.warehouse_proj.access.AccessService;
import com.example.warehouse_proj.access.RoleRepository;
import com.example.warehouse_proj.auth.AuthDtos.LoginRequest;
import com.example.warehouse_proj.auth.AuthDtos.RegisterRequest;
import com.example.warehouse_proj.auth.AuthDtos.TokenResponse;
import com.example.warehouse_proj.identity.AppUser;
import com.example.warehouse_proj.identity.AppUserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Only an approved account can sign in, refresh its session, or use the API. */
class AuthServiceApprovalTests {

    private static final String PASSWORD = "correct-password";

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private AppUserRepository users;
    private JwtService jwt;
    private AuthService service;
    private AppUser user;

    @BeforeEach
    void setUp() {
        users = mock(AppUserRepository.class);
        jwt = mock(JwtService.class);
        when(jwt.generateAccessToken(any())).thenReturn("access");
        when(jwt.generateRefreshToken(any())).thenReturn("refresh");
        when(jwt.accessTokenLifetime()).thenReturn(Duration.ofMinutes(15));
        when(jwt.refreshTokenLifetime()).thenReturn(Duration.ofDays(7));
        service = new AuthService(users, encoder, jwt, mock(RoleRepository.class), true);

        user = new AppUser("Test", "User", "a@example.com", encoder.encode(PASSWORD));
        when(users.findByEmailIgnoreCase("a@example.com")).thenReturn(Optional.of(user));
    }

    private ResponseStatusException loginFails(String password) {
        return assertThrows(ResponseStatusException.class,
                () -> service.login(new LoginRequest("a@example.com", password)));
    }

    @Test
    void anApprovedUserCanSignIn() {
        user.setApproved(true);

        TokenResponse tokens = service.login(new LoginRequest("a@example.com", PASSWORD));

        assertEquals("access", tokens.accessToken());
    }

    @Test
    void anUnapprovedUserCannotSignInEvenWithTheRightPassword() {
        ResponseStatusException e = loginFails(PASSWORD);

        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        assertEquals(AuthService.NOT_APPROVED_MESSAGE, e.getReason());
        assertEquals(null, user.getRefreshToken(), "no session may be started");
        verify(jwt, never()).generateAccessToken(any());
    }

    @Test
    void aWrongPasswordIsStillJustUnauthorizedSoApprovalCannotBeProbed() {
        ResponseStatusException e = loginFails("wrong-password");

        assertEquals(HttpStatus.UNAUTHORIZED, e.getStatusCode());
    }

    @Test
    void approvalWithdrawnAfterSigningInStopsTheRefreshToken() {
        user.setApproved(true);
        service.login(new LoginRequest("a@example.com", PASSWORD));
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn(user.getId().toString());
        when(jwt.parse("refresh", JwtService.REFRESH)).thenReturn(claims);
        when(users.findByIdAndActiveTrue(user.getId())).thenReturn(Optional.of(user));

        assertNotNull(service.refresh("refresh"), "approved: the session can be renewed");

        user.setApproved(false);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.refresh("refresh"));
        assertEquals(HttpStatus.UNAUTHORIZED, e.getStatusCode());
    }

    @Test
    void anUnapprovedUsersAccessTokenGetsNoAccess() {
        when(users.findByIdAndActiveTrue(user.getId())).thenReturn(Optional.of(user));
        AccessService access = new AccessService(users);

        assertTrue(access.summaryFor(user.getId()).isEmpty());

        user.setApproved(true);
        assertTrue(access.summaryFor(user.getId()).isPresent());
    }

    @Test
    void selfRegisteredAccountsWaitForApprovalAndGetNoTokens() {
        when(users.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);

        service.register(new RegisterRequest("New", "Person", "new@example.com", "long-enough-password"));

        ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
        verify(users).save(saved.capture());
        assertFalse(saved.getValue().isApproved());
        verify(jwt, never()).generateAccessToken(any());
    }

    @Test
    void parseFailuresStillMeanInvalidRefresh() {
        when(jwt.parse("bad", JwtService.REFRESH)).thenThrow(new JwtException("bad"));

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.refresh("bad"));

        assertEquals(HttpStatus.UNAUTHORIZED, e.getStatusCode());
    }
}
