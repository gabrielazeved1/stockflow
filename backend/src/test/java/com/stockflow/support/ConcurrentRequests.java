package com.stockflow.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.springframework.web.client.RestClient;

public final class ConcurrentRequests {

    private ConcurrentRequests() {
    }

    public record Response(int status, String body) {
    }

    // todas as threads ficam prontas e são liberadas juntas pelo latch para maximizar a disputa
    public static List<Response> fire(int count, IntFunction<RestClient.RequestHeadersSpec<?>> request)
            throws Exception {
        var ready = new CountDownLatch(count);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(count)) {
            var futures = new ArrayList<Future<Response>>();
            for (int i = 0; i < count; i++) {
                var spec = request.apply(i);
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return spec.exchange((req, res) -> new Response(res.getStatusCode().value(), body(res)));
                }));
            }
            if (!ready.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("threads não ficaram prontas a tempo");
            }
            start.countDown();
            var responses = new ArrayList<Response>();
            for (var future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return List.copyOf(responses);
        }
    }

    private static String body(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response)
            throws IOException {
        return new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    public static long countStatus(List<Response> responses, int status) {
        return responses.stream().filter(r -> r.status() == status).count();
    }
}
