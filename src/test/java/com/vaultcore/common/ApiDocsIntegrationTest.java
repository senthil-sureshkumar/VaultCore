package com.vaultcore.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class ApiDocsIntegrationTest extends AbstractIntegrationTest {

    /** Endpoints that exist only in src/test (TestProtectedController); they never ship, so they are not documented. */
    private static final Set<String> TEST_ONLY_PATHS = Set.of("/api/test/secured", "/api/admin/ping");

    @Autowired
    private TestApi api;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    private JsonNode spec;

    @BeforeEach
    void loadSpec() throws Exception {
        // No token on purpose: the docs must be readable before you have signed in.
        ResponseEntity<String> response = api.call(HttpMethod.GET, "/v3/api-docs", null, null, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        spec = mapper.readTree(response.getBody());
    }

    @Test
    void swaggerUiIsServedWithoutLogin() {
        ResponseEntity<String> ui = api.call(HttpMethod.GET, "/swagger-ui/index.html", null, null, String.class);

        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody()).containsIgnoringCase("swagger");
    }

    @Test
    void everyApiEndpointInTheCodeIsDocumented() {
        Set<String> inCode = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            for (String path : info.getPathPatternsCondition().getPatternValues()) {
                if (path.startsWith("/api/") && !TEST_ONLY_PATHS.contains(path)) {
                    info.getMethodsCondition().getMethods().forEach(m -> inCode.add(m.name() + " " + path));
                }
            }
        }
        Set<String> inSpec = new TreeSet<>();
        spec.get("paths").fields().forEachRemaining(path ->
                path.getValue().fieldNames().forEachRemaining(method ->
                        inSpec.add(method.toUpperCase() + " " + path.getKey())));

        assertThat(inCode).as("endpoints found in the controllers").hasSizeGreaterThanOrEqualTo(14);
        assertThat(inSpec).containsAll(inCode);
    }

    @Test
    void everyOperationHasAHumanSummary() {
        spec.get("paths").fields().forEachRemaining(path -> {
            if (!TEST_ONLY_PATHS.contains(path.getKey())) {
                path.getValue().elements().forEachRemaining(op -> assertThat(op.path("summary").asText())
                        .as("summary of %s %s", path.getKey(), op.path("operationId").asText()).isNotBlank());
            }
        });
    }

    @Test
    void protectedEndpointsRequireTheBearerTokenAndOpenOnesDoNot() {
        assertThat(spec.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
        assertThat(spec.at("/components/securitySchemes/bearerAuth/bearerFormat").asText()).isEqualTo("JWT");
        // global default: everything needs the token...
        assertThat(spec.get("security").toString()).contains("bearerAuth");
        // ...except register, login, refresh, logout and health, which opt out with an empty list.
        for (String open : new String[]{"/api/auth/register", "/api/auth/login", "/api/auth/refresh",
                "/api/auth/logout"}) {
            JsonNode op = spec.at("/paths/" + open.replace("/", "~1") + "/post");
            assertThat(op.has("security")).as(open).isTrue();
            assertThat(op.get("security")).as(open).isEmpty();
        }
        JsonNode health = spec.at("/paths/~1api~1health/get");
        assertThat(health.get("security")).isEmpty();
        assertThat(spec.at("/paths/~1api~1transfers/post").has("security")).isFalse();
    }

    @Test
    void transferDocumentsTheIdempotencyKeyAndItsStatusCodes() {
        JsonNode post = spec.at("/paths/~1api~1transfers/post");

        JsonNode header = null;
        for (JsonNode p : post.get("parameters")) {
            if ("Idempotency-Key".equals(p.get("name").asText())) {
                header = p;
            }
        }
        assertThat(header).isNotNull();
        assertThat(header.get("in").asText()).isEqualTo("header");
        assertThat(header.get("required").asBoolean()).isTrue();
        assertThat(post.get("responses").fieldNames()).toIterable()
                .contains("200", "201", "400", "404", "409", "422", "429");
    }

    @Test
    void theCallerIsNeverExposedAsARequestParameter() {
        // @AuthenticationPrincipal comes from the token, not from the client.
        assertThat(spec.toString()).doesNotContain("AuthenticatedUser");
    }

    @Test
    void docsAreDescribedAsAmountsInMinorUnits() {
        assertThat(spec.at("/info/description").asText()).contains("minor units").contains("Authorize");
    }
}
