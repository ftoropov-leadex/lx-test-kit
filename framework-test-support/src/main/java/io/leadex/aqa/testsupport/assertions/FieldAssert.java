package io.leadex.aqa.testsupport.assertions;

import com.fasterxml.jackson.databind.JsonNode;
import org.assertj.core.api.AbstractAssert;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;

/**
 * Fluent value-level assertions for a single JSON field, scoped inside the
 * {@code field(path, f -> ...)} consumer on {@link BodyAssert}.
 *
 * <p>All public methods are intercepted by {@code AllureAspectJ} via LTW — no manual
 * {@code Allure.step()} calls are needed.
 *
 * <p><b>Navigation-tolerant, validation-strict:</b> {@link BodyAssert#field(String, java.util.function.Consumer)}
 * never throws — it always produces a {@code FieldAssert} even when the field is absent. Each
 * terminal method here owns its missing-node semantics and fails with a field-specific message.
 *
 * <p>Terminal methods return {@code this} so multiple assertions can be chained on the same
 * field inside the consumer (e.g. {@code f -> f.isNotBlank().hasValue(x)}).
 *
 * <p>{@code matchesSchema} / {@code matchesSnapshot} are intentionally absent — they live
 * on {@link BodyAssert} only and always validate the full response.
 */
public final class FieldAssert extends AbstractAssert<FieldAssert, JsonNode> {

    private final String path;

    FieldAssert(JsonNode value, String path) {
        super(value, FieldAssert.class);
        this.path = path;
    }

    // ── Terminal assertions ──────────────────────────────────────────────────

    /**
     * Asserts the field exists and is non-null.
     */
    public FieldAssert isPresent() {
        if (actual.isMissingNode()) {
            failWithMessage("Expected field '%s' to be non-null but field was missing", path);
        }
        if (actual.isNull()) {
            failWithMessage("Expected field '%s' to be non-null but was null", path);
        }
        return this;
    }

    /**
     * Asserts the field exists and its value equals {@code expected}.
     *
     * A null expectation requires explicit JSON null. Missing paths always fail.
     *
     * <p>Supports {@code String}, {@code Integer}/{@code int}, {@code Long}/{@code long},
     * {@code Double}/{@code double}, {@code Boolean}/{@code boolean}, and {@code BigDecimal}
     * comparisons via type-aware extraction from the {@link JsonNode}.
     *
     * <p>{@code BigDecimal} expectations compare scale-insensitively against any numeric
     * node ({@code 7.745} matches a response carrying {@code 7.7450}) — required for
     * dataset decimals from {@code ExtractTestData}, which are always {@code BigDecimal}.
     */
    public FieldAssert hasValue(Object expected) {
        String kind = switch (expected) {
            case null -> "NULL";
            case String ignored -> "STRING";
            case Boolean ignored -> "BOOLEAN";
            case Number ignored -> "NUMBER";
            default -> expected.getClass().getSimpleName();
        };
        if (actual.isMissingNode()) {
            failWithMessage("Expected field '%s' to equal %s <%s> but field was missing", path, kind, expected);
        }
        boolean matches = switch (expected) {
            case null -> actual.isNull();
            case String text -> text.equals(actual.textValue());
            case Boolean flag -> actual.isBoolean() && flag == actual.booleanValue();
            case BigDecimal decimal -> actual.isNumber() && decimal.compareTo(actual.decimalValue()) == 0;
            case Number number -> number.equals(actual.numberValue());
            default -> false;
        };
        if (!matches) {
            failWithMessage("Expected field '%s' to equal %s <%s> but was %s <%s>",
                    path, kind, expected, actual.getNodeType(), actual);
        }
        return this;
    }

    /**
     * Asserts the field exists and its text value is non-blank (non-null, non-empty,
     * non-whitespace-only).
     */
    public FieldAssert isNotBlank() {
        if (actual.isMissingNode()) {
            failWithMessage("Expected field '%s' to be non-blank but field was missing", path);
        }
        if (!actual.isTextual() || actual.textValue().isBlank()) {
            failWithMessage("Expected field '%s' to be non-blank text but was %s <%s>",
                    path, actual.getNodeType(), actual);
        }
        return this;
    }

    /** Checks a zero-based, nonempty raw URI path segment without decoding escapes. */
    public FieldAssert hasPathSegment(int index, String expected) {
        if (!actual.isTextual()) {
            failWithMessage("Expected field '%s' path segment [%d] to equal STRING <%s> but was %s <%s>",
                    path, index, expected, actual.getNodeType(), actual);
        }
        String link = actual.textValue();
        String raw;
        try {
            raw = new URI(link).getRawPath();
        } catch (URISyntaxException cause) {
            throw new AssertionError("Malformed URI at '" + path + "': " + link
                    + ", expected segment [" + index + "] <" + expected + ">", cause);
        }
        String[] segments = raw == null ? new String[0]
                : (raw.startsWith("/") ? raw.substring(1) : raw).split("/", -1);
        if (index < 0 || index >= segments.length || segments[index].isEmpty()
                || !segments[index].equals(expected)) {
            failWithMessage("Expected field '%s' path segment [%d] to equal STRING <%s> in STRING <%s>",
                    path, index, expected, link);
        }
        return this;
    }

    /** Accepts an empty string, array or object. */
    public FieldAssert isEmpty() {
        return checkEmpty(true);
    }

    /** Counts whitespace and null-valued entries as content. */
    public FieldAssert isNotEmpty() {
        return checkEmpty(false);
    }

    private FieldAssert checkEmpty(boolean expected) {
        String requirement = expected ? "empty" : "non-empty";
        if (!actual.isTextual() && !actual.isContainerNode()) {
            failWithMessage("Expected field '%s' to be %s string, array or object but was %s",
                    path, requirement, actual.getNodeType());
        }
        boolean empty = actual.isTextual() ? actual.textValue().isEmpty() : actual.isEmpty();
        if (empty != expected) {
            failWithMessage("Expected field '%s' to be %s but was %s <%s>",
                    path, requirement, actual.getNodeType(), actual);
        }
        return this;
    }
}
