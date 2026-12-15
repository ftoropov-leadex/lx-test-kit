package io.leadex.aqa.model;

import com.fasterxml.jackson.databind.JsonNode;
import io.leadex.aqa.json.JacksonProvider;

import java.util.Map;

public record ApiResponse<T>(
    int statusCode,
    Map<String, String> headers,
    T body,
    long durationMs,
    String correlationId,
    String rawBody
) {
    /**
     * Reads a required object field from a response parsed as {@code JsonNode.class}.
     * The dot path names object fields only; array indexing is unsupported. Conversion
     * uses {@link JacksonProvider#defaultMapper()}, even when the client parsed the
     * response tree with a custom mapper.
     *
     * @throws IllegalArgumentException if the path or type is invalid
     * @throws IllegalStateException if the body or value is missing, blank, or cannot be converted
     */
    public <V> V required(String dotPath, Class<V> type) {
        if (type == null) {
            throw new IllegalArgumentException("Required value type must not be null");
        }
        if (dotPath == null || dotPath.isBlank()) {
            throw new IllegalArgumentException("Required value path must not be empty");
        }
        String[] segments = dotPath.split("\\.", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.contains("[") || segment.contains("]")) {
                throw new IllegalArgumentException("Invalid required value path '" + dotPath
                        + "': empty segments and array indexing are unsupported");
            }
        }
        if (!(body instanceof JsonNode node)) {
            throw failure(dotPath, type, "body must be read as JsonNode.class", null);
        }
        for (String segment : segments) {
            if (!node.isObject()) {
                throw failure(dotPath, type, node.isArray()
                        ? "array indexing is unsupported" : "expected a JSON object before field '" + segment + "'", null);
            }
            node = node.get(segment);
            if (node == null || node.isNull()) {
                throw failure(dotPath, type, "missing or null field '" + segment + "'", null);
            }
        }
        if (node.isTextual() && node.textValue().isBlank()) {
            throw failure(dotPath, type, "blank string", null);
        }
        try {
            V value = JacksonProvider.defaultMapper().convertValue(node, type);
            if (value == null) {
                throw failure(dotPath, type, "conversion returned null", null);
            }
            return value;
        } catch (IllegalArgumentException exception) {
            throw failure(dotPath, type, "conversion failed", exception);
        }
    }

    private IllegalStateException failure(String path, Class<?> type, String reason, Throwable cause) {
        return new IllegalStateException("Cannot read required path '" + path + "' as "
                + type.getSimpleName() + ": " + reason + "; rawBody=" + rawBody, cause);
    }
}
