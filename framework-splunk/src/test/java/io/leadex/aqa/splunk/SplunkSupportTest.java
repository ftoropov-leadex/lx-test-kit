package io.leadex.aqa.splunk;

import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;

public class SplunkSupportTest {
    @Test
    public void missingConfiguration() throws Exception {
        runIsolated("missing");
    }

    @Test
    public void concurrentAccess() throws Exception {
        runIsolated("configured");
    }

    private void runIsolated(String mode) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("splunk.test.classpath", System.getProperty("java.class.path")),
                getClass().getName(), mode).redirectErrorStream(true);
        builder.environment().keySet().removeIf(k -> k.startsWith("SPLUNK_"));
        if (mode.equals("configured")) {
            builder.environment().put("SPLUNK_BASE_URL", "https://example.invalid");
        }
        Process process = builder.start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as(new String(process.getInputStream().readAllBytes())).isZero();
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        Class.forName(SplunkSupport.class.getName());
        if (args[0].equals("missing")) {
            Throwable first = catchThrowable(SplunkSupport::client);
            Throwable second = catchThrowable(SplunkSupport::client);
            System.out.println(first + " / " + second);
            for (Throwable failure : new Throwable[]{first, second}) {
                assertThat(failure).isInstanceOf(IllegalStateException.class).hasMessageContaining("SPLUNK_BASE_URL");
            }
        } else {
            try (var pool = Executors.newFixedThreadPool(8)) {
                var tasks = Stream.<Callable<SplunkClient>>generate(() -> SplunkSupport::client).limit(32).toList();
                var clients = pool.invokeAll(tasks);
                var shared = SplunkSupport.client();
                assertThat(shared).isNotNull();
                for (var client : clients) assertThat(client.get()).isSameAs(shared);
            }
        }
    }
}
