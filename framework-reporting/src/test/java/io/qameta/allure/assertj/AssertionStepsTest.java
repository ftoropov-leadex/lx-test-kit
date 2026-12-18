package io.qameta.allure.assertj;

import io.leadex.aqa.model.ApiResponse;
import io.leadex.aqa.testsupport.assertions.ApiResponseAssert;
import io.qameta.allure.Allure;
import io.qameta.allure.model.StepResult;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class AssertionStepsTest {
    private ApiResponseAssert<String> response(String json) {
        return ApiResponseAssert.assertThat(new ApiResponse<>(200, Map.of(), json, 0, "", json));
    }

    private List<StepResult> steps() {
        List<StepResult> steps = new ArrayList<>();
        Allure.getLifecycle().updateTestCase(test -> steps.addAll(test.getSteps()));
        return steps;
    }

    private void verify(List<StepResult> steps, String... expected) {
        Assert.assertEquals(steps.stream().map(s -> s.getStatus() + " " + s.getName()).toList(),
                List.of(expected));
    }

    @Test
    public void typedValues() {
        var response = response("{\"n\":null,\"s\":\"null\"}");
        response.body(b -> b.field("n", f -> f.hasValue(null)).field("s", f -> f.hasValue("null")));
        Assert.expectThrows(AssertionError.class, () -> response.body(b -> b.field("s", f -> f.hasValue(null))));
        response.hasStatus(200);
        var roots = steps();
        verify(roots, "PASSED body", "FAILED body", "PASSED status 200");
        var fields = roots.getFirst().getSteps();
        verify(fields, "PASSED field 'n'", "PASSED field 's'");
        verify(fields.getFirst().getSteps(), "PASSED value is null");
        verify(fields.getLast().getSteps(), "PASSED value is 'null'");
        var failed = roots.get(1).getSteps();
        verify(failed, "FAILED field 's'");
        verify(failed.getFirst().getSteps(), "FAILED value is null");
        Assert.assertTrue(failed.getFirst().getStatusDetails().getMessage().contains("field 's'"));
    }
}
