package com.example.warehouse_proj.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The whole application, with its real security filters, migrations and locks, on a real PostgreSQL.
 *
 * <p>Needs Docker (see DockerRequired).
 *
 * <p>The settings below win over application.properties and any local .env, so a run never depends on them.
 * The datasource URL is deliberately unusable: only the container may be connected to.
 *
 * <p>All test classes share one database, so each test creates records of its own with unique names.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://invalid.invalid:5432/none",
        "spring.datasource.username=none",
        "spring.datasource.password=none",
        "app.jwt.secret=aW50ZWdyYXRpb24tdGVzdC1vbmx5LXNpZ25pbmcta2V5LTAxMjM0NTY3ODk=",
        "app.admin.email=" + IntegrationTest.ADMIN_EMAIL,
        "app.admin.password=" + IntegrationTest.ADMIN_PASSWORD,
        "app.seed.enabled=false",
        "app.auth.registration-enabled=false",
        "app.password-reset.log-links=false",
        "app.rate-limit.per-user=0",
        "app.rate-limit.per-address=0"
})
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
@ExtendWith(DockerRequired.class)
abstract class IntegrationTest {

    static final String ADMIN_EMAIL = "admin@example.test";
    static final String ADMIN_PASSWORD = "integration-test-password";

    @Autowired
    MockMvc mvc;

    /** Signs in and returns the access token. */
    String signIn(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}""".formatted(email, password)))
                .andReturn();
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    String signInAsAdmin() throws Exception {
        return signIn(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    MvcResult send(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andReturn();
    }

    MvcResult sendJson(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return send(request.contentType(MediaType.APPLICATION_JSON).content(json), token);
    }

    /** POSTs and returns the body of the 201 answer. */
    String create(String token, String path, String json) throws Exception {
        MvcResult result = sendJson(post(path), token, json);
        assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return result.getResponse().getContentAsString();
    }

    String read(String token, String path) throws Exception {
        MvcResult result = send(get(path), token);
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return result.getResponse().getContentAsString();
    }

    MvcResult update(String token, String path, String json) throws Exception {
        return sendJson(put(path), token, json);
    }

    static String id(String body) {
        return JsonPath.read(body, "$.id");
    }

    /** Letters only, so it is also valid as part of a person's name. */
    static String unique() {
        return UUID.randomUUID().toString().replace("-", "").chars()
                .mapToObj(c -> String.valueOf((char) ('a' + Character.digit(c, 16))))
                .limit(12)
                .reduce("", String::concat);
    }
}
