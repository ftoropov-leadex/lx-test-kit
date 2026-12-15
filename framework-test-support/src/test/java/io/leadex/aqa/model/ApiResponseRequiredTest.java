package io.leadex.aqa.model;

import com.fasterxml.jackson.databind.JsonNode;
import io.leadex.aqa.json.JacksonProvider;
import org.testng.annotations.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ApiResponseRequiredTest {
    private ApiResponse<Object> response(String json) throws Exception {
        return new ApiResponse<>(200, Map.of(), JacksonProvider.defaultMapper().readTree(json), 0, null, json);
    }

    @Test
    public void readsFieldsAndPreservesTextIdentifiers() throws Exception {
        var response = response("{\"id\":\"00123\",\"result\":{\"count\":4,\"0\":\"key\"}}");
        assertThat(response.required("id", String.class)).isEqualTo("00123");
        assertThat(response.required("result.count", Integer.class)).isEqualTo(4);
        assertThat(response.required("result.0", String.class)).isEqualTo("key");
    }

    @Test
    public void rejectsInvalidArguments() throws Exception {
        var response = response("{\"a\":{\"b\":1},\"items\":[{\"id\":1}]}");
        for (String path : new String[]{"", " ", "a..b", "a.", "items[0].id"}) {
            assertThatThrownBy(() -> response.required(path, String.class))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> response.required(null, String.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> response.required("a.b", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> response.required("items.0.id", String.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("array indexing");
    }

    @Test
    public void reportsMissingAndBlankValues() throws Exception {
        String json = "{\"a\":{\"nullValue\":null,\"empty\":\"\",\"spaces\":\"  \"}}";
        var response = response(json);
        for (String path : new String[]{"a.absent", "missing.value", "a.nullValue", "a.empty", "a.spaces"}) {
            assertThatThrownBy(() -> response.required(path, String.class))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(path).hasMessageContaining("String").hasMessageContaining(json);
        }
    }

    @Test
    public void preservesConversionFailure() throws Exception {
        var response = response("{\"result\":{\"count\":\"not-an-integer\"}}");
        assertThatThrownBy(() -> response.required("result.count", Integer.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("result.count")
                .hasMessageContaining("Integer").hasMessageContaining(response.rawBody())
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void requiresJsonNodeBody() {
        for (Object body : new Object[]{"{}", new Object()}) {
            var response = new ApiResponse<>(200, Map.of(), body, 0, null, "raw");
            assertThatThrownBy(() -> response.required("result.id", String.class))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("JsonNode.class")
                    .hasMessageContaining("result.id").hasMessageContaining("String").hasMessageContaining("raw");
        }
        ApiResponse<JsonNode> response = new ApiResponse<>(200, Map.of(), null, 0, null, "raw");
        assertThatThrownBy(() -> response.required("result.id", String.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JsonNode.class");
    }
}
