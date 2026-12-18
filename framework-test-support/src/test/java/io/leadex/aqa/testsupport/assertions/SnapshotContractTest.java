package io.leadex.aqa.testsupport.assertions;

import io.leadex.aqa.model.ApiResponse;
import org.testng.annotations.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SnapshotContractTest {
    private static final String JSON = """
        {"error":{"code":1,"detail":null,"extra":true},"other":0,"values":[1,2],
         "DateTime":"2026-12-18T23:59:59"}
        """;

    private void check(String json) {
        ApiResponseAssert.assertThat(new ApiResponse<>(400, Map.of(), json, 0, "", json))
                .hasStatus(400).body(b -> b.matchesSnapshot("stable-error"));
    }

    @Test
    public void permitsOnlyExtraPropertiesAndFormattedTimeVariation() {
        check(JSON);
        for (String invalid : new String[]{"null", "42", "\"2026-12-18\"", "\"2026-12-18T24:00:00\"",
                "\"2026-12-18T23:59:59Z\"", "\"2026-12-18T23:59:59.123\""}) {
            reject(JSON.replace("\"2026-12-18T23:59:59\"", invalid));
        }
        reject(JSON.replace("DateTime", "missing"));
        reject(JSON.replace("detail", "missing"));
        reject(JSON.replace("null", "\"null\""));
        reject(JSON.replace("code\":1", "code\":2"));
        reject(JSON.replace("[1,2]", "[2,1]"));
        reject(JSON.replace("[1,2]", "[1,2,3]"));
    }

    private void reject(String json) {
        assertThatThrownBy(() -> check(json)).isInstanceOf(AssertionError.class);
    }
}
