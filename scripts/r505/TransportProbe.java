import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Isolated synthetic transport experiment: same shared JDK client and deadlines as ES reader. */
public class TransportProbe {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        int workers = Integer.parseInt(args[1]);
        int waves = Integer.parseInt(args[2]);
        URI endpoint = URI.create(
                "http://127.0.0.1:" + port + "/laoban-dict-v1-probe/_search?probe=true");
        int failures = 0;
        int attempts = workers * waves;
        try (var client = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(500))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
                var executor = Executors.newFixedThreadPool(workers)) {
            for (int wave = 0; wave < waves; wave++) {
                var ready = new CountDownLatch(workers);
                var go = new CountDownLatch(1);
                var tasks = new ArrayList<Future<String>>();
                for (int slot = 0; slot < workers; slot++) {
                    String body = "{\"probe\":" + (wave * workers + slot) + "}";
                    tasks.add(executor.submit(() -> {
                        ready.countDown();
                        go.await();
                        try {
                            var request = HttpRequest.newBuilder(endpoint)
                                    .timeout(Duration.ofSeconds(2))
                                    .header("Content-Type", "application/json")
                                    .POST(HttpRequest.BodyPublishers.ofString(body))
                                    .build();
                            var result = client.send(request, HttpResponse.BodyHandlers.ofString());
                            if (result.statusCode() != 200 || !result.body().equals(body)) {
                                return "status_or_body_mismatch";
                            }
                            return null;
                        } catch (java.io.IOException failure) {
                            return failure.getClass().getSimpleName();
                        }
                    }));
                }
                if (!ready.await(10, TimeUnit.SECONDS)) {
                    go.countDown();
                    throw new IllegalStateException("probe workers not ready");
                }
                go.countDown();
                for (var task : tasks) {
                    String error = task.get(10, TimeUnit.SECONDS);
                    if (error != null) {
                        failures++;
                        if (failures <= 10) System.err.println("wave=" + wave + " error=" + error);
                    }
                }
                Thread.sleep(5);
            }
        }
        System.out.printf("attempts=%d successes=%d failures=%d%n", attempts, attempts - failures, failures);
        if (failures != 0) System.exit(1);
    }
}
