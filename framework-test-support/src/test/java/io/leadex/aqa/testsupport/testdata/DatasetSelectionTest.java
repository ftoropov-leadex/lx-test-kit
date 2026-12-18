package io.leadex.aqa.testsupport.testdata;

import org.testng.annotations.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.*;

public class DatasetSelectionTest {
    private static final String DATA = "data/selection.json";

    @Test
    public void selectsNamedRowsInFileOrder() {
        assertThat(Arrays.asList(ExtractTestData.from(DATA))).extracting(row -> ((DataRow) row[0]).caseName())
                .containsExactly("a", null, "b", "c");
        assertThat(Arrays.asList(ExtractTestData.from(DATA, "c", "unknown", "a")))
                .extracting(row -> ((DataRow) row[0]).caseName()).containsExactly("a", "c");
        assertThat(Arrays.asList(ExtractTestData.from(DATA, "unknown"))).isEmpty();
        assertThat(Arrays.asList(ExtractTestData.from(DATA, new String[0]))).isEmpty();
        assertThatThrownBy(() -> ExtractTestData.from(DATA, "b", "b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void retainsOriginalIndexAndLoadedValues() {
        Object[][] rows = ExtractTestData.from(DATA, "b");
        assertThat(Arrays.asList(rows)).hasSize(1);
        DataRow row = (DataRow) rows[0][0];
        assertThat(row.caseName()).isEqualTo("b");
        assertThat(row.getString("generated")).matches("[0-9]{6}");
        assertThat(row.getMap("nested")).containsEntry("item", null);
        assertThatThrownBy(() -> row.getMap("nested").clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> row.get("missing")).hasMessageContaining("row 2");
    }

    @Test
    public void validatesEvenUnselectedRows() {
        for (String path : new String[]{"data/duplicates.json", "data/blank.json"}) {
            assertThatThrownBy(() -> ExtractTestData.from(path, "unknown"))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("caseName");
        }
    }
}
