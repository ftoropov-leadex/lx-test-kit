# lx-test-kit

Multi-module REST API test framework. Java 21 · Gradle 9.4 · TestNG · REST Assured · Allure.

## Prerequisites

- Java 21
- Gradle wrapper scripts included (`./gradlew`) — the wrapper **jar** is not committed, so bootstrap it once with a local Gradle: `gradle wrapper --gradle-version 9.4.0`
- [Allure CLI](https://allurereport.org/docs/install/) for local reports
- GitHub Packages read access (`GITHUB_ACTOR` / `GITHUB_TOKEN`)

## Quick start

Add the repository and single bundle dependency to your `build.gradle.kts`:

```kotlin
repositories {
    maven {
        url = uri("https://maven.pkg.github.com/ftoropov-leadex/lx-test-kit")
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    testImplementation("systems.leadex.lxtestkit:framework-bundle:1.2.0")
}
```

`framework-bundle` re-exports all modules via `api()` — no other framework dependencies needed.

## Modules

```
framework-bundle  (umbrella, re-exports everything)
├── api ──► framework-core          (leaf — zero internal deps)
├── api ──► framework-test-support  ──► api: framework-core
├── api ──► framework-reporting     ──► api: framework-core
│                                   └── impl: framework-test-support
└── api ──► framework-splunk        ──► api: framework-core
```

| Module | Responsibility |
|--------|---------------|
| `framework-core` | `HttpClient` interface, `RestAssuredHttpClient`, `CorrelationIdFilter`, config, `ApiResponse<T>` |
| `framework-test-support` | `BaseApiTest`, `ApiRequestBuilder`, AssertJ DSL (`ApiResponseAssert`, `BodyAssert`, `FieldAssert`), schema/snapshot validators, retry, network detection |
| `framework-reporting` | Allure TestNG listener, `AllureHttpFilter` (request/response attachments), `AllureAspectJ` LTW for automatic assertion steps |
| `framework-splunk` | `SplunkClient`, `SplunkQueryBuilder`, `SplunkResponseAssert` / `SplunkRowAssert` DSL |
| `framework-bundle` | Umbrella POM — no source |

## Test architecture

Tests extend `BaseApiTest`, override `domain()`, and call endpoints by key:

```java
public class PostmanEchoIntegrationTest extends BaseApiTest {

    @Override
    protected String domain() { return "postman-echo"; }

    @Test(description = "GET /get should match schema and snapshot contract")
    public void shouldMatchEchoGetContractAndSnapshot() {
        var response = call("get-echo", String.class)
                .query("suite", "integration")
                .send();

        ApiResponseAssert.assertThat(response)
                .hasStatus(200)
                .body(b -> b
                        .field("args.suite", f -> f.hasValue("integration"))
                        .matchesSchema("schemas/postman-echo-get.schema.json")
                        .matchesSnapshot("postman-echo-get"));
    }
}
```

Call flow: `call()` → `ApiRequestBuilder` → `UrlResolver` → `RestAssuredHttpClient` → `CorrelationIdFilter`.
Allure HTTP steps are attached automatically by `AllureHttpFilter`. Do **not** add `Allure.step()` manually — `AllureAspectJ` LTW generates assertion steps automatically.

### Upgrading to 1.2.0

`hasValue(null)` matches only an explicit JSON null. Allure shows `value is null` and `value is 'null'` for JSON null and the string respectively. Missing paths always fail equality. Containers never equal their serialized text. BigDecimal comparison ignores scale. `isNotBlank()` requires text. Field checks `isEmpty()` and `isNotEmpty()` accept only strings, arrays and objects. Whitespace counts as text and null entries count toward size. Missing, null, numeric and boolean values fail both checks. Body-level `isNotEmpty()` still requires a nonempty array.

Use suite-local schemas for structure, cardinality, formats and allowed sets. Require an array in Schema before using `isEmpty()` to expect an empty list. Use suite-local snapshots for repeatable responses, including stable errors with an agreed timestamp regex. Extra object properties are allowed recursively. Array length and order must match. Keep status, business values and dynamic comparisons visible in the DSL. Report gaps to the framework owner. Keep manual checks out of tests and fixtures.

Both iterators resolve a dotted path relative to the current body and return the parent. Empty collections run zero callbacks. A missing, null or wrong container fails. The first failed check retains its cause and path. Allure nests `element [0]` under `each array element of 'items'` and `field 'self'` under `each object value of 'links'`. The leaf `path segment [1] equals '007'` compares a complete nonempty raw URI segment. Count from zero after one leading slash. Interior empty segments retain their positions. Authority, query and fragment are excluded. Escapes and leading zeros stay intact.

`ExtractTestData.from(DATASET)` loads every row. `ExtractTestData.from(DATASET, "open", "closed")` validates and resolves the full file first, then selects named rows in file order. Unnamed rows and unknown selectors are skipped. Duplicate selectors fail. Zero matches or an explicit empty selector array produce zero rows. Check actual invocation counts.

`String.class` returns raw text. Typed calls decode JSON and `+json` media types at any status and attempt JSON when Content-Type is absent. Blank or explicitly non-JSON responses return a Java null body with status and raw text intact. A JSON literal null read as `JsonNode.class` yields NullNode. Invalid JSON, trailing content and mapping errors fail in `send()` with HTTP context and the Jackson cause. Check status before `required()`. Retry policy is unchanged. `SplunkSupport.client()` caches successful construction only. Each missing configuration error names its variable.

```java
ApiResponseAssert.assertThat(response).hasStatus(200)
    .body(b -> b.field("error", f -> f.hasValue(null))
        .field("warnings", f -> f.isEmpty())
        .eachArrayElement("items", item -> item.field("id", f -> f.hasValue("007")))
        .eachObjectValue("links", link -> link.hasPathSegment(1, "007")));
```

> Version 1.1.1 adds `ApiRequestBuilder.body(Object)` and `ApiResponse.required(path, type)`. Existing tests can upgrade from 1.1.0 without changing their request or response code.

Explicit-null rule — no hidden transformations: `.query()`, `.pathParam()`, `.header()` send `null` as the literal string `"null"`; `.bodyField()` writes a field as JSON `null`; `.body(null)` writes root JSON `null`. Without either body setter, no body is sent. `.body(Map.of())` sends `{}`, and `.body("")` sends a JSON string. Use `.body(Map.of("name", "example"))` for a complete body; it also accepts POJOs, JSON nodes, lists, and scalars. Repeated `.body()` calls replace the whole body. Mixing `.body()` with `.bodyField()` in either order throws `IllegalStateException`.

### Required response values

For a value needed by the next request, read the response as `JsonNode.class`, check its HTTP status, then use `String id = response.required("result.id", String.class)`. `required` follows object fields separated by dots (including numeric field names), rejects array indexing, missing or blank values, and conversion failures, and includes the path, expected type, and raw body in extraction errors. It converts with the framework's default Jackson mapper, even if the client used a custom mapper to read the tree. Keep contract checks in `ApiResponseAssert`.

### AssertJ DSL

Entry point: `ApiResponseAssert.assertThat(response)`.

| Class | Role |
|-------|------|
| `ApiResponseAssert<T>` | Entry point. `hasStatus(int)`, `body(Consumer<BodyAssert>)`. Both return `SELF`. |
| `AbstractApiResponseAssert` | Parses `rawBody` once (lazy-cached `JsonNode`). |
| `BodyAssert` | `isNotEmpty()`, `hasField(dotPath)`, `matchesSchema(path)`, `matchesSnapshot(name)`, plus lambda-scoped navigation: `eachArrayElement(String, Consumer<BodyAssert>)`, `eachObjectValue(String, Consumer<FieldAssert>)`, `field(dotPath, Consumer<FieldAssert>)`, `at(int, Consumer<BodyAssert>)`, `first(Consumer<BodyAssert>)`. All return `BodyAssert`. |
| `FieldAssert` | Terminal assertions: `hasValue(Object)`, `isNotBlank()`, `isEmpty()`, `isNotEmpty()`, `hasPathSegment(int, String)`, `isPresent()`. All return `this` (`FieldAssert`), so several checks chain per field inside the consumer (`f -> f.isNotBlank().hasValue(x)`). |

Navigation is **lambda-scoped**: `field`/`at`/`first` take a `Consumer` and run their assertions inside their own execution window, so the Allure report nests steps — `body > field 'Code' > value is '0'` — instead of rendering siblings. Example:

```java
ApiResponseAssert.assertThat(response)
        .body(b -> b
                .field("Code",      f -> f.hasValue(0))
                .field("user.name", f -> f.isNotBlank()));
```

Array roots can use a separate nonempty step. Both `first` and `at` check the index themselves.

```java
ApiResponseAssert.assertThat(response)
        .body(b -> b
                .isNotEmpty()
                .first(el -> el.field("name", f -> f.isNotBlank())));
```

`.matchesSchema()` and `.matchesSnapshot()` always validate the **full original `rawBody`**, regardless of cursor depth. Both are only on `BodyAssert` — they are absent from `FieldAssert` by design.

## Environment variables

| Variable | Required | Default | Used by |
|----------|----------|---------|---------|
| `FRAMEWORK_BASE_URL` | yes | — | `ConfigResolver` |
| `FRAMEWORK_DOMAINS_PATH` | yes | — | `BaseApiTest` |
| `FRAMEWORK_ENV` | no | `dev` | `ConfigResolver` |
| `FRAMEWORK_CONNECT_TIMEOUT` | no | `5000` | `ConfigResolver` |
| `FRAMEWORK_READ_TIMEOUT` | no | `15000` | `ConfigResolver` |
| `FRAMEWORK_CLIENT_NAME` | no | `""` | `BaseApiTest` (Basic Auth) |
| `FRAMEWORK_CLIENT_SECRET` | no | `""` | `BaseApiTest` (Basic Auth) |
| `FRAMEWORK_RETRY_COUNT` | no | `0` | `FrameworkRetryAnalyzer` (max retries; `0` = off) |
| `FRAMEWORK_RETRY_ON` | no | `""` | `FrameworkRetryAnalyzer` (csv: `network`, `timeout`, `5xx`; empty = any non-assertion failure) |
| `FRAMEWORK_RETRY_DELAY_MS` | no | `0` | `FrameworkRetryAnalyzer` (sleep between attempts, ms) |
| `FRAMEWORK_REPORT_HIDE_POLLS` | no | `true` | `AllureHttpFilter` (`false` = report every HTTP call, plumbing included) |
| `FRAMEWORK_REPORT_POLL_PATHS` | no | `/services/auth/login,/services/search/jobs/export,/services/search/jobs/*` | `AllureHttpFilter` (csv of path patterns whose calls are executed but not reported as steps; `*` = one path segment, `**` = tail) |
| `SPLUNK_BASE_URL` | yes* | — | `SplunkConnectionConfig` |
| `SPLUNK_ALLOW_UNTRUSTED_SSL` | no | `false` | `SplunkConnectionConfig` |
| `SPLUNK_EARLIEST_TIME` | no | `-15m` | `SplunkSearchConfig` (SPL `earliest_time` for default queries) |
| `SPLUNK_AWAIT_TIMEOUT_S` | no | `60` | `SplunkSearchConfig` (`awaitNonEmpty` / `awaitResults` timeout, seconds) |
| `CI` | no | `""` | `AllureTestNgListener` (non-blank suppresses local `executor.json`) |
| `GITHUB_ACTOR` / `GITHUB_TOKEN` | CI only | — | GitHub Packages publish/resolve |

> \* `SPLUNK_BASE_URL` is resolved on the first real Splunk call, not at class load: `SplunkSupport` lazily initializes its client (initialization-on-demand holder), so a suite that never calls Splunk needs no `SPLUNK_*` vars. A missing var surfaces as `IllegalStateException` naming it at that first call.

## Running tests

```bash
# All tests
./gradlew test

# With retry (env-driven; disabled by default)
FRAMEWORK_RETRY_COUNT=2 FRAMEWORK_RETRY_ON=network,timeout,5xx FRAMEWORK_RETRY_DELAY_MS=500 ./gradlew test
```

> `./gradlew` needs the bootstrap jar, which is not committed — see *Prerequisites*. After the one-time
> `gradle wrapper --gradle-version 9.4.0`, the commands above work as written; alternatively substitute
> `gradle` for `./gradlew` if a local Gradle 9.4 is on `PATH`.

## Allure reports

Results are written to `build/allure-results`. Use Allure CLI:

```bash
# Serve live report
allure serve build/allure-results

# Generate static report
allure generate build/allure-results -o build/allure-report
```
