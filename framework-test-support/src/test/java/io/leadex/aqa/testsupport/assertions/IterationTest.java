package io.leadex.aqa.testsupport.assertions;

import io.leadex.aqa.model.ApiResponse;
import org.testng.annotations.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

public class IterationTest {
    private ApiResponseAssert<String> response(String json) {
        return ApiResponseAssert.assertThat(new ApiResponse<>(200, Map.of(), json, 0, "", json));
    }

    @Test
    public void childScopesKeepRootContractsAndParentChaining() {
        response("""
                {"root":true,"rows":[{"groups":[[{"id":1},{"id":2}]],"empty":[],"links":{}}]}
                """).body(b -> b.eachArrayElement("rows", row -> row
                .eachArrayElement("groups", group -> group
                        .first(item -> item.field("id", f -> f.hasValue(1)))
                        .at(1, item -> item.field("id", f -> f.hasValue(2))
                                .matchesSchema("schemas/iteration.json").matchesSnapshot("iteration")))
                .eachArrayElement("empty", item -> fail("unexpected element"))
                .eachObjectValue("links", link -> fail("unexpected link")))
                .field("root", f -> f.hasValue(true)));
    }

    @Test
    public void pathsAndCauses() {
        var result = response("{\"rows\":[{\"id\":1},{\"id\":2},{\"id\":3}]}");
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> result.body(b -> b.eachArrayElement("rows", row -> {
            calls.incrementAndGet();
            row.field("id", f -> f.hasValue(1));
        }))).isInstanceOf(AssertionError.class).hasCauseInstanceOf(AssertionError.class)
                .hasMessageContaining("rows[1].id").hasMessageContaining("NUMBER <2>");
        assertThat(calls.get()).isEqualTo(2);
        var unrelated = new IllegalArgumentException();
        assertThatThrownBy(() -> result.body(b -> b.eachArrayElement("rows", row -> {
            throw unrelated;
        }))).isSameAs(unrelated);
        assertThatThrownBy(() -> response("[[{}]]").body(b -> b.first(x -> x.at(0,
                y -> y.field("missing.child", FieldAssert::isPresent)))))
                .hasMessageContaining("[0][0].missing.child");
    }

    @Test
    public void literalKeysAndNullEntries() {
        var result = response("{\"links\":{\"a.b\":1,\"0\":2,\"extra\":null},\"id\":5}");
        AtomicInteger calls = new AtomicInteger();
        Object[] values = {1, 2, null};
        result.body(b -> b.eachObjectValue("links", f -> f.hasValue(values[calls.getAndIncrement()]))
                .field("id", f -> f.hasValue(5)));
        assertThat(calls.get()).isEqualTo(3);
        assertThatThrownBy(() -> result.body(b -> b.eachObjectValue("links", f -> f.hasValue(2))))
                .hasMessageContaining("links[\"a.b\"]").hasCauseInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> result.body(b -> b.eachObjectValue("links", FieldAssert::isPresent)))
                .hasMessageContaining("links.extra");
    }

    @Test
    public void wrongContainers() {
        var result = response("{\"n\":null,\"text\":\"[]\",\"num\":1}");
        for (String path : new String[]{"missing", "n", "text", "num"}) {
            assertThatThrownBy(() -> result.body(b -> b.eachArrayElement(path, x -> {})))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(path);
            assertThatThrownBy(() -> result.body(b -> b.eachObjectValue(path, x -> {})))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(path);
        }
    }

    @Test
    public void rejectsSwappedContainersAndLocatesNestedFailures() {
        var result = response("{\"rows\":[{\"links\":{},\"groups\":[{\"id\":3}]}]}");
        assertThatThrownBy(() -> result.body(b -> b.eachObjectValue("rows", f -> {})))
                .isInstanceOf(AssertionError.class).hasMessageContainingAll("rows", "OBJECT", "ARRAY");
        assertThatThrownBy(() -> result.body(b -> b.eachArrayElement("rows", row ->
                row.eachArrayElement("links", item -> {}))))
                .isInstanceOf(AssertionError.class).hasMessageContainingAll("rows[0].links", "ARRAY", "OBJECT");
        assertThatThrownBy(() -> result.body(b -> b.eachArrayElement("rows", row ->
                row.eachArrayElement("groups", group -> group.field("id", f -> f.hasValue(4))))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("rows[0].groups[0].id");
    }

    @Test
    public void rawSegments() {
        for (String link : new String[]{"/orders/007", "orders/007", "https://example.invalid/orders/007/x?q#frag"}) {
            link(link).body(b -> b.field("url", f -> f.hasPathSegment(1, "007").isNotBlank()));
        }
        link("/x//a%2Fb").body(b -> b.field("url", f -> f.hasPathSegment(2, "a%2Fb")));
        for (String link : new String[]{"/orders/7", "/orders/0070", "/orders//007", "/orders?q=007",
                "/orders/a#007", "/orders/a%2F007", "/orders/007%2Fx", "/orders/other/007",
                "/orders/007 %", "/orders/", "mailto:007", "https://007/x"}) {
            assertThatThrownBy(() -> link(link).body(b -> b.field("url", f -> f.hasPathSegment(1, "007"))))
                    .isInstanceOf(AssertionError.class).hasMessageContaining("url").hasMessageContaining("007").hasMessageContaining(link);
        }
        assertThatThrownBy(() -> response("{\"url\":42}").body(b -> b.field("url", f -> f.hasPathSegment(0, "42"))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("NUMBER");
    }

    private ApiResponseAssert<String> link(String link) {
        return response("{\"url\":\"" + link + "\"}");
    }
}
