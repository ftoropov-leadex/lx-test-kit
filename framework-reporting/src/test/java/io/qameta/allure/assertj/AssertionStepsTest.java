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

    @Test
    public void emptiness() {
        var response = response("{\"items\":[],\"more\":[null]}");
        response.body(b -> b.field("items", f -> f.isEmpty()).field("more", f -> f.isNotEmpty()));
        Assert.expectThrows(AssertionError.class, () -> response.body(b -> b.field("more", f -> f.isEmpty())));
        Assert.expectThrows(AssertionError.class, () -> response.body(b -> b.field("items", f -> f.isNotEmpty())));
        var roots = steps();
        verify(roots, "PASSED body", "FAILED body", "FAILED body");
        var fields = roots.getFirst().getSteps();
        verify(fields, "PASSED field 'items'", "PASSED field 'more'");
        verify(fields.getFirst().getSteps(), "PASSED is empty");
        verify(fields.getLast().getSteps(), "PASSED not empty");
        verify(roots.get(1).getSteps().getFirst().getSteps(), "FAILED is empty");
        verify(roots.get(2).getSteps().getFirst().getSteps(), "FAILED not empty");
    }

    @Test
    public void iteration() {
        var response = response("""
                {"rows":[{"id":1},{"id":2}],"links":{"Self":"/items/007","Next":"/items/008"}}
                """);
        response.body(b -> b.eachArrayElement("rows", row -> row.hasField("id"))
                .eachObjectValue("links", f -> f.hasPathSegment(0, "items")));
        Assert.expectThrows(AssertionError.class, () -> response.body(b ->
                b.eachArrayElement("rows", row -> row.field("id", f -> f.hasValue(1)))));
        Assert.expectThrows(AssertionError.class, () -> response.body(b ->
                b.eachObjectValue("links", f -> f.hasPathSegment(1, "007"))));
        response.hasStatus(200);

        var roots = steps();
        verify(roots, "PASSED body", "FAILED body", "FAILED body", "PASSED status 200");
        var passed = roots.getFirst().getSteps();
        verify(passed, "PASSED each array element of 'rows'", "PASSED each object value of 'links'");
        verify(passed.getFirst().getSteps(), "PASSED element [0]", "PASSED element [1]");
        verify(passed.getLast().getSteps(), "PASSED field 'Self'", "PASSED field 'Next'");
        var rows = roots.get(1).getSteps().getFirst();
        verify(rows.getSteps(), "PASSED element [0]", "FAILED element [1]");
        Assert.assertTrue(rows.getStatusDetails().getMessage().contains("rows[1].id"));
        var links = roots.get(2).getSteps().getFirst();
        verify(links.getSteps(), "PASSED field 'Self'", "FAILED field 'Next'");
        verify(links.getSteps().getLast().getSteps(), "FAILED path segment [1] equals '007'");
        Assert.assertTrue(links.getStatusDetails().getMessage().contains("links.Next"));
    }
}
