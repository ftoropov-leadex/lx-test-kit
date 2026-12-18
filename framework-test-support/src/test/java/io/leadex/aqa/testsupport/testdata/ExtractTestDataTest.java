package io.leadex.aqa.testsupport.testdata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.sun.net.httpserver.HttpServer;
import io.leadex.aqa.config.EndpointDefinition;
import io.leadex.aqa.config.HttpVerb;
import io.leadex.aqa.http.RestAssuredHttpClient;
import io.leadex.aqa.testsupport.assertions.ApiResponseAssert;
import io.leadex.aqa.testsupport.client.ApiRequestBuilder;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BigDecimal round-trip proof (task A7): dataset parse keeps the exact written decimal
 * scale, and {@code .bodyField} writes that exact representation on the wire —
 * {@code 7.745} stays {@code 7.745}, {@code 100.00} stays {@code 100.00}
 * (never {@code 100.0}, never {@code 1E+2}).
 *
 * <p>Self-contained by design: JDK-native mock server, no {@code BaseApiTest},
 * no env vars, no {@code domains.properties}.
 */
public class ExtractTestDataTest {

    private static final String DATASET = "data/bigdecimal-rows.json";

    private volatile String capturedUri;
    private volatile String capturedHeader;
    private HttpServer server;
    private String baseUrl;
    private final List<String> capturedBodies = new CopyOnWriteArrayList<>();
    private final List<String> capturedMethods = new CopyOnWriteArrayList<>();
    private final List<String> capturedContentTypes = new CopyOnWriteArrayList<>();

    @BeforeClass
    public void startMock() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/capture", exchange -> {
            capturedUri = exchange.getRequestURI().toString();
            capturedHeader = exchange.getRequestHeaders().getFirst("X-Value");
            capturedMethods.add(exchange.getRequestMethod());
            capturedContentTypes.add(exchange.getRequestHeaders().getFirst("Content-Type"));
            capturedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] ok = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, ok.length);
            exchange.getResponseBody().write(ok);
            exchange.close();
        });
        server.createContext("/gateway", exchange -> {
            try (exchange) {
                byte[] html = "<html>timeout</html>".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/html");
                exchange.sendResponseHeaders(504, html.length);
                exchange.getResponseBody().write(html);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterClass(alwaysRun = true)
    public void stopMock() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void datasetDecimalsArriveAsExactScaleBigDecimal() {
        Object[][] rows = ExtractTestData.from(DATASET);

        assertThat(rows.length).isEqualTo(2);
        assertThat(((DataRow) rows[0][0]).getDecimal("amount")).isInstanceOf(BigDecimal.class);
        assertThat(((DataRow) rows[0][0]).getDecimal("amount").toString()).isEqualTo("7.745");
        assertThat(((DataRow) rows[1][0]).getDecimal("amount")).isInstanceOf(BigDecimal.class);
        assertThat(((DataRow) rows[1][0]).getDecimal("amount").toString()).isEqualTo("100.00");
    }

    @Test
    public void bodyFieldWritesExactDecimalOnTheWire() {
        capturedBodies.clear();
        Object[][] rows = ExtractTestData.from(DATASET);
        RestAssuredHttpClient client = new RestAssuredHttpClient(
                new RequestSpecBuilder().setContentType(ContentType.JSON).build());
        EndpointDefinition capture = new EndpointDefinition(HttpVerb.POST, "/capture");

        for (Object[] row : rows) {
            new ApiRequestBuilder<>(client, baseUrl, capture, String.class)
                    .bodyField("amount", ((DataRow) row[0]).getDecimal("amount"))
                    .send();
        }

        assertThat(capturedBodies).containsExactly(
                "{\"amount\":7.745}",
                "{\"amount\":100.00}");
    }

    /**
     * Byte-exact proof that request bodies go on the wire through the framework's own mapper
     * ({@code JacksonProvider.defaultMapper()}), not REST Assured's classpath-discovered one:
     * dates as ISO strings instead of {@code [2026,1,14]} / epoch, while null / empty string /
     * empty array / decimal scale keep their exact representation and field order.
     */
    @Test
    public void bodyFieldsSerializeToExactWireBytes() {
        capturedBodies.clear();
        RestAssuredHttpClient client = new RestAssuredHttpClient(
                new RequestSpecBuilder().setContentType(ContentType.JSON).build());
        EndpointDefinition capture = new EndpointDefinition(HttpVerb.POST, "/capture");

        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("inner", "value");

        new ApiRequestBuilder<>(client, baseUrl, capture, String.class)
                .bodyField("date", LocalDate.of(2026, 1, 14))
                .bodyField("offsetDateTime",
                        OffsetDateTime.of(2026, 1, 14, 10, 30, 0, 0, ZoneOffset.UTC))
                .bodyField("amount", new BigDecimal("10.50"))
                .bodyField("explicitNull", null)
                .bodyField("emptyString", "")
                .bodyField("emptyList", List.of())
                .bodyField("nested", nested)
                .send();

        assertThat(capturedBodies).containsExactly(
                "{\"date\":\"2026-01-14\","
                    + "\"offsetDateTime\":\"2026-01-14T10:30:00Z\","
                    + "\"amount\":10.50,"
                    + "\"explicitNull\":null,"
                    + "\"emptyString\":\"\","
                    + "\"emptyList\":[],"
                    + "\"nested\":{\"inner\":\"value\"}}");
    }

    @Test
    public void completeBodyMatchesFieldsByteForByte() {
        capturedBodies.clear();
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("inner", "value");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("date", LocalDate.of(2026, 1, 14));
        payload.put("amount", new BigDecimal("10.50"));
        payload.put("explicitNull", null);
        payload.put("emptyString", "");
        payload.put("nested", nested);

        ApiRequestBuilder<String> fields = request(HttpVerb.POST);
        payload.forEach(fields::bodyField);
        fields.send();
        request(HttpVerb.POST).body(payload).send();

        assertThat(capturedBodies).containsExactly(
                "{\"date\":\"2026-01-14\",\"amount\":10.50,\"explicitNull\":null,\"emptyString\":\"\",\"nested\":{\"inner\":\"value\"}}",
                "{\"date\":\"2026-01-14\",\"amount\":10.50,\"explicitNull\":null,\"emptyString\":\"\",\"nested\":{\"inner\":\"value\"}}");
    }

    @Test
    public void completeBodySupportsShapesReplacementAndNoBody() {
        capturedBodies.clear();
        request(HttpVerb.POST).send();
        request(HttpVerb.POST).body(null).send();
        request(HttpVerb.POST).body(Map.of()).send();
        request(HttpVerb.POST).body(List.of()).send();
        request(HttpVerb.POST).body("").send();
        request(HttpVerb.POST).body("hello").send();
        request(HttpVerb.POST).body(null).body(42).send();
        request(HttpVerb.POST).body(List.of(1, 2)).send();
        request(HttpVerb.POST).body("old").body(JsonNodeFactory.instance.objectNode().put("name", "new")).send();
        request(HttpVerb.POST).body(Map.of("old", true)).body(null).send();
        request(HttpVerb.POST).body(new Person("Ada")).send();
        assertThat(capturedBodies).containsExactly("", "null", "{}", "[]", "\"\"", "\"hello\"", "42", "[1,2]",
                "{\"name\":\"new\"}", "null", "{\"name\":\"Ada\"}");
    }

    @Test
    public void mixingBodySettersPreservesOriginalBody() {
        capturedBodies.clear();
        ApiRequestBuilder<String> complete = request(HttpVerb.POST).body(null);
        assertThatThrownBy(() -> complete.bodyField("lost", true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bodyField").hasMessageContaining("body()");
        complete.send();

        ApiRequestBuilder<String> completeMap = request(HttpVerb.POST).body(Map.of("kept", true));
        assertThatThrownBy(() -> completeMap.bodyField("lost", true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bodyField").hasMessageContaining("body()");
        completeMap.send();

        ApiRequestBuilder<String> fields = request(HttpVerb.POST).bodyField("first", 1)
                .bodyField("second", null).bodyField("first", 2);
        assertThatThrownBy(() -> fields.body(Map.of("lost", true)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bodyField").hasMessageContaining("body()");
        assertThatThrownBy(() -> fields.body(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bodyField").hasMessageContaining("body()");
        fields.send();
        assertThat(capturedBodies).containsExactly("null", "{\"kept\":true}", "{\"first\":2,\"second\":null}");
    }

    @Test
    public void completeBodyUsesAllMethodsAndJsonContentType() {
        capturedBodies.clear();
        capturedMethods.clear();
        capturedContentTypes.clear();
        for (HttpVerb verb : HttpVerb.values()) {
            request(verb).body(Map.of("value", 1)).send();
        }
        assertThat(capturedMethods).containsExactly("GET", "POST", "PUT", "PATCH", "DELETE");
        assertThat(capturedBodies).containsExactly("{\"value\":1}", "{\"value\":1}",
                "{\"value\":1}", "{\"value\":1}", "{\"value\":1}");
        assertThat(capturedContentTypes).allSatisfy(value -> assertThat(value).startsWith("application/json"));
    }

    @Test
    public void explicitNullParametersReachTheWire() {
        new ApiRequestBuilder<>(new RestAssuredHttpClient(new RequestSpecBuilder().build()),
                baseUrl, new EndpointDefinition(HttpVerb.GET, "/capture/{id}"), String.class)
                .pathParam("id", null).query("value", null).header("X-Value", null).send();
        assertThat(capturedUri).isEqualTo("/capture/null?value=null");
        assertThat(capturedHeader).isEqualTo("null");
        request(HttpVerb.GET).send();
        assertThat(capturedUri).isEqualTo("/capture");
        assertThat(capturedHeader).isNull();
    }

    @Test
    public void gatewayStatusRemainsAssertable() {
        var response = new ApiRequestBuilder<>(new RestAssuredHttpClient(new RequestSpecBuilder().build()),
                baseUrl, new EndpointDefinition(HttpVerb.GET, "/gateway"), JsonNode.class).send();
        ApiResponseAssert.assertThat(response).hasStatus(504);
        assertThatThrownBy(() -> ApiResponseAssert.assertThat(response).hasStatus(200))
                .isInstanceOf(AssertionError.class).hasMessageContaining("504");
    }

    private ApiRequestBuilder<String> request(HttpVerb verb) {
        return new ApiRequestBuilder<>(new RestAssuredHttpClient(
                new RequestSpecBuilder().setContentType(ContentType.JSON).build()),
                baseUrl, new EndpointDefinition(verb, "/capture"), String.class);
    }

    public record Person(String name) {}
}
