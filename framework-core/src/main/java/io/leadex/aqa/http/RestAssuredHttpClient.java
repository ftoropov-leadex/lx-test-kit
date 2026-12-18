package io.leadex.aqa.http;

import io.leadex.aqa.json.JacksonProvider;
import io.leadex.aqa.model.ApiResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.config.HeaderConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.response.Response;
import io.restassured.specification.QueryableRequestSpecification;
import io.restassured.specification.RequestSpecification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Core HTTP client implementation backed by REST Assured.
 * REST Assured is a non-replaceable foundation of this framework.
 */
public final class RestAssuredHttpClient implements HttpClient {

    private static final Logger log = LoggerFactory.getLogger(RestAssuredHttpClient.class);

    private final RequestSpecification baseSpec;
    private final ObjectMapper objectMapper;

    public RestAssuredHttpClient(RequestSpecification baseSpec) {
        this(baseSpec, JacksonProvider.defaultMapper());
    }

    public RestAssuredHttpClient(RequestSpecification baseSpec, ObjectMapper objectMapper) {
        this.baseSpec = baseSpec;
        this.objectMapper = objectMapper;
    }

    @Override
    public <T> ApiResponse<T> send(HttpRequest request, Class<T> responseType) {
        Objects.requireNonNull(request, "HttpRequest must not be null");
        Objects.requireNonNull(request.method(), "HTTP method must not be null");
        Objects.requireNonNull(request.url(), "Request URL must not be null");

        RequestSpecification spec = RestAssured.given().spec(baseSpec);

        Map<String, ?> queryParams = request.queryParams();
        if (queryParams != null && !queryParams.isEmpty()) {
            spec.queryParams(queryParams);
        }

        Map<String, String> headers = request.headers();
        if (headers != null && !headers.isEmpty()) {
            // Per-call headers OVERWRITE same-named base-spec headers (RA's default is a
            // comma-merge — a per-call Content-Type would otherwise become two values).
            // overwriteHeadersWithName only takes effect if the HeaderConfig is in place
            // before spec.headers(...) runs; the merged spec config is kept intact except
            // for the swapped HeaderConfig, so timeouts etc. from the base spec survive.
            String[] names = headers.keySet().toArray(new String[0]);
            HeaderConfig overwrite = HeaderConfig.headerConfig()
                .overwriteHeadersWithName(names[0], Arrays.copyOfRange(names, 1, names.length));
            RestAssuredConfig merged = spec instanceof QueryableRequestSpecification queryable
                ? queryable.getConfig()
                : null;
            spec.config(merged == null
                ? RestAssuredConfig.config().headerConfig(overwrite)
                : merged.headerConfig(overwrite));
            spec.headers(headers);
        }

        Object body = request.body();
        String wireBody = body == null ? null : writeBody(body);
        if (wireBody != null) {
            spec.body(wireBody);
        }

        Response response = switch (request.method()) {
            case GET    -> spec.get(request.url());
            case POST   -> spec.post(request.url());
            case PUT    -> spec.put(request.url());
            case PATCH  -> spec.patch(request.url());
            case DELETE -> spec.delete(request.url());
        };

        String rawBody = response.getBody() == null ? "" : response.getBody().asString();
        Map<String, String> responseHeaders = new LinkedHashMap<>();
        response.getHeaders().asList().forEach(header -> responseHeaders.put(header.getName(), header.getValue()));
        String echoed = response.getHeader("x-correlation-id");
        String correlationId = echoed != null ? echoed : CorrelationIdFilter.currentId();
        if (echoed != null) {
            String minted = CorrelationIdFilter.currentId();
            if (minted != null && !echoed.equals(minted)) {
                log.warn("Echoed x-correlation-id '{}' differs from the minted id '{}'", echoed, minted);
            }
        }

        int status = response.statusCode();
        long duration = response.time();
        String contentType = response.getHeader("Content-Type");
        log.info("{} {} → {} ({}ms) [correlationId={}]",
            request.method(), request.url(), status, duration, correlationId);

        if (log.isDebugEnabled()) {
            if (queryParams != null && !queryParams.isEmpty()) {
                log.debug("  query params: {}", queryParams);
            }
            if (headers != null && !headers.isEmpty()) {
                log.debug("  request headers: {}", headers);
            }
            if (wireBody != null) {
                log.debug("  request body: {}", wireBody);
            }
            log.debug("  response body: {}", rawBody);
        }

        T decoded;
        try {
            decoded = deserializeBody(rawBody, contentType, responseType);
        } catch (JsonProcessingException cause) {
            throw new IllegalStateException("""
                    Unable to deserialize response as %s
                    %s %s
                    HTTP %d
                    Content-Type: %s
                    CorrelationId: %s
                    Raw body: %s
                    Cause: %s""".formatted(responseType.getSimpleName(), request.method(), request.url(),
                    status, contentType == null ? "<absent>" : contentType, correlationId, rawBody,
                    cause.getClass().getSimpleName()), cause);
        }
        return new ApiResponse<>(status, responseHeaders, decoded, duration, correlationId, rawBody);
    }

    /**
     * Serializes the collected body fields with the framework's own mapper — the same
     * {@link JacksonProvider#defaultMapper()} used for responses — so the bytes on the wire
     * are independent of REST Assured's classpath-discovered mapper and of any consumer-side
     * {@code RestAssured.config}.
     */
    private String writeBody(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize request body", exception);
        }
    }

    private <T> T deserializeBody(String rawBody, String contentType, Class<T> responseType)
            throws JsonProcessingException {
        if (responseType == String.class) {
            return responseType.cast(rawBody);
        }
        if (rawBody == null || rawBody.isBlank()) {
            return null;
        }
        if (contentType != null && !contentType.isBlank()) {
            String mediaType = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            if (!mediaType.equals("application/json") && !mediaType.endsWith("+json")) {
                return null;
            }
        }
        return objectMapper.readerFor(responseType)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readValue(rawBody);
    }
}
