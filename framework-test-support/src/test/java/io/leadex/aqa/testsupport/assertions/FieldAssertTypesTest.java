package io.leadex.aqa.testsupport.assertions;

import io.leadex.aqa.model.ApiResponse;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FieldAssertTypesTest {
    private static final String JSON = """
        {"n":null,"s":"null","other":"ok","num":1,"flag":true,"obj":{},"arr":[],
         "blank":"  ","empty":"","nested":{"text":"[]"},"items":[null],"map":{"k":null},"decimal":1.25,"big":3000000000}
        """;

    private void check(String path, Consumer<FieldAssert> assertion) {
        ApiResponseAssert.assertThat(new ApiResponse<>(200, Map.of(), JSON, 0, "", JSON))
                .hasStatus(200).body(b -> b.field(path, assertion));
    }

    @Test
    public void explicitNull() {
        check("n", f -> f.hasValue(null));
    }

    @Test
    public void scalars() {
        check("s", f -> f.isNotBlank().hasValue("null"));
        check("num", f -> f.hasValue(1));
        check("big", f -> f.hasValue(3000000000L));
        check("decimal", f -> f.hasValue(1.25));
        check("flag", f -> f.hasValue(true));
    }

    @DataProvider
    public Object[][] mismatches() {
        return new Object[][] {
            {"s", null, "STRING"}, {"n", "null", "NULL"}, {"other", null, "STRING"},
            {"num", null, "NUMBER"}, {"flag", null, "BOOLEAN"}, {"obj", null, "OBJECT"},
            {"arr", null, "ARRAY"}, {"other", "null", "STRING"}, {"num", "null", "NUMBER"},
            {"flag", "null", "BOOLEAN"}, {"obj", "null", "OBJECT"}, {"arr", "null", "ARRAY"},
            {"absent", null, "missing"}, {"missing.child", null, "missing"},
            {"absent", "null", "missing"}, {"missing.child", "null", "missing"},
            {"obj", "{}", "OBJECT"}, {"arr", "[]", "ARRAY"}, {"num", "1", "NUMBER"},
            {"flag", "true", "BOOLEAN"}
        };
    }

    @Test(dataProvider = "mismatches")
    public void mismatch(String path, Object expected, String type) {
        assertThatThrownBy(() -> check(path, f -> f.hasValue(expected)))
                .isInstanceOf(AssertionError.class).hasMessageContaining(path)
                .hasMessageContaining(type).hasMessageContaining(expected == null ? "NULL" : "STRING");
    }

    @DataProvider
    public Object[][] notText() {
        return new Object[][] {{"n"}, {"flag"}, {"num"}, {"obj"}, {"arr"}, {"absent"}};
    }

    @Test(dataProvider = "notText")
    public void rejectsNonText(String path) {
        assertThatThrownBy(() -> check(path, FieldAssert::isNotBlank))
                .isInstanceOf(AssertionError.class).hasMessageContaining(path);
    }

    @Test
    public void rejectsBlank() {
        rejectsNonText("blank");
        rejectsNonText("empty");
    }

    @Test
    public void emptyAndNonEmptyAreComplementaryForSupportedKinds() {
        for (String path : new String[]{"empty", "arr", "obj"}) {
            check(path, f -> f.isEmpty().isPresent());
            rejects(path, FieldAssert::isNotEmpty);
        }
        for (String path : new String[]{"blank", "items", "map", "other", "nested.text"}) {
            check(path, f -> f.isNotEmpty().isPresent());
            rejects(path, FieldAssert::isEmpty);
        }
    }

    @Test
    public void unsupportedKindsRejectBothChecks() {
        for (String path : new String[]{"absent.child", "num", "flag", "n"}) {
            rejects(path, FieldAssert::isEmpty);
            rejects(path, FieldAssert::isNotEmpty);
        }
    }

    private void rejects(String path, Consumer<FieldAssert> assertion) {
        assertThatThrownBy(() -> check(path, assertion))
                .isInstanceOf(AssertionError.class).hasMessageContaining(path);
    }
}
