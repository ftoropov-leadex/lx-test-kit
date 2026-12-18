package io.leadex.aqa.http;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.sun.net.httpserver.HttpServer;
import io.leadex.aqa.config.HttpVerb;
import io.leadex.aqa.model.ApiResponse;
import io.restassured.builder.RequestSpecBuilder;
import org.testng.annotations.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

public class HttpDecodingTest {
    private static final String HTML = "<html>Bad Gateway</html>";
    private static final String JSON = "{\"item_id\":2}";
    private static final String TYPE = "application/json";
    private final ObjectMapper mapper = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    private final RestAssuredHttpClient client = new RestAssuredHttpClient(new RequestSpecBuilder().build(), mapper);

    record Item(int itemId) {}

    private <T> ApiResponse<T> read(int status, String type, String text, Class<T> target) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/read", exchange -> {
            try (exchange) {
                if (type != null) exchange.getResponseHeaders().add("cOnTeNt-TyPe", type);
                exchange.getResponseHeaders().add("x-correlation-id", "local-123");
                byte[] bytes = text.getBytes(UTF_8);
                exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length != 0) exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/read";
            return client.send(new HttpRequest(HttpVerb.GET, url, Map.of(), Map.of(), null), target);
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void htmlGateway() throws IOException {
        var response = read(504, "text/html", HTML, JsonNode.class);
        assertThat(response.body()).isNull();
        assertThat(response.rawBody()).isEqualTo(HTML);
        assertThat(response.statusCode()).isEqualTo(504);
        assertThat(response.durationMs()).isNotNegative();
        assertThat(response.headers()).containsValue("text/html");
        assertThat(response.correlationId()).isEqualTo("local-123");
    }

    @Test
    public void plainJson() throws IOException {
        var plain = read(404, "text/plain", JSON, Item.class);
        assertThat(plain.body()).isNull();
        assertThat(plain.rawBody()).isEqualTo(JSON);
    }

    @Test
    public void jsonMediaAndAbsentTypeUseClientMapper() throws IOException {
        assertThat(read(200, TYPE, JSON, Item.class).body()).isEqualTo(new Item(2));
        assertThat(read(400, "Application/Problem+JSON; charset=UTF-8", JSON, Item.class).body()).isEqualTo(new Item(2));
        assertThat(read(500, "APPLICATION/JSON; charset=utf-8", JSON, Item.class).body()).isEqualTo(new Item(2));
        assertThat(read(200, null, JSON, Item.class).body()).isEqualTo(new Item(2));
    }

    @Test
    public void rawBlankAndLiteralNull() throws IOException {
        for (String value : new String[]{HTML, " ", "null", JSON}) {
            assertThat(read(200, TYPE, value, String.class).body()).isEqualTo(value);
        }
        var literal = read(200, TYPE, "null", JsonNode.class);
        assertThat(literal.body().isNull()).isTrue();
        assertThat(literal.rawBody()).isEqualTo("null");
        assertThat(read(204, null, "", JsonNode.class).body()).isNull();
        var blank = read(200, TYPE, "  ", JsonNode.class);
        assertThat(blank.body()).isNull();
        assertThat(blank.rawBody()).isEqualTo("  ");
    }

    @Test
    public void syntaxFailure() {
        assertThatThrownBy(() -> read(502, TYPE, HTML, JsonNode.class))
                .isInstanceOf(IllegalStateException.class).hasCauseInstanceOf(JsonParseException.class)
                .hasMessageContainingAll("GET http://127.0.0.1:", "/read", "HTTP 502", TYPE,
                        "local-123", HTML, "JsonNode", "JsonParseException");
    }

    @Test
    public void missingTypeFailure() {
        assertThatThrownBy(() -> read(502, null, HTML, JsonNode.class))
                .hasCauseInstanceOf(JsonParseException.class).hasMessageContaining("Content-Type: <absent>");
    }

    @Test
    public void incompatibleDto() {
        assertThatThrownBy(() -> read(200, TYPE, "[]", Item.class))
                .hasCauseInstanceOf(JsonMappingException.class).hasMessageContainingAll("Item", "HTTP 200", "[]",
                        "MismatchedInputException");
    }

    @Test
    public void trailingTokens() {
        assertThatThrownBy(() -> read(200, TYPE, "{} {}", JsonNode.class))
                .hasCauseInstanceOf(JsonMappingException.class).hasMessageContaining("{} {}");
    }
}
