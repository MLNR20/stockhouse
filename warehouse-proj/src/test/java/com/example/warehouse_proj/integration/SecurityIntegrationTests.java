package com.example.warehouse_proj.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The real filter chain: tokens, roles and the deny-by-default rule. */
class SecurityIntegrationTests extends IntegrationTest {

    private static final String PASSWORD = "another-test-password";

    @Test
    void callsWithoutAValidTokenAreRefused() throws Exception {
        mvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aWrongPasswordIsRefused() throws Exception {
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "wrong-password"}""".formatted(ADMIN_EMAIL)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aViewerCanReadButNotWrite() throws Exception {
        String viewer = newViewer(true);
        String token = signIn(viewer, PASSWORD);

        assertEquals(200, send(get("/api/v1/products"), token).getResponse().getStatus());
        assertEquals(403, sendJson(post("/api/v1/categories"), token, """
                {"name": "Not allowed"}""").getResponse().getStatus());
        assertEquals(403, send(get("/api/v1/users"), token).getResponse().getStatus());
    }

    @Test
    void aUserWaitingForApprovalCannotSignIn() throws Exception {
        String user = newViewer(false);

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}""".formatted(user, PASSWORD)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aRouteWithNoRuleIsClosedEvenToAnAdmin() throws Exception {
        assertEquals(403, send(get("/api/v1/no-such-thing"), signInAsAdmin()).getResponse().getStatus());
    }

    /** Adds a user with the viewer role and returns their email. */
    private String newViewer(boolean approved) throws Exception {
        String admin = signInAsAdmin();
        List<String> ids = JsonPath.read(read(admin, "/api/v1/access/roles"), "$[?(@.name == 'viewer')].id");
        String email = unique() + "@example.test";
        create(admin, "/api/v1/users", """
                {"firstName": "Vera", "lastName": "Viewer", "email": "%s", "password": "%s", "roleId": "%s",
                 "approved": %s}""".formatted(email, PASSWORD, ids.getFirst(), approved));
        return email;
    }
}
