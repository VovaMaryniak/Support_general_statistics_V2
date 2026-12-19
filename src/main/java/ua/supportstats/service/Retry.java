package ua.supportstats.service;

import java.util.concurrent.Callable;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

/** Повтор HTTP-запитів при мережевих збоях, 429 та 5xx з експоненційною паузою. */
public final class Retry {
    private Retry() {
    }

    public static <T> T call(Callable<T> action) throws Exception {
        return call(action, 4, 2000);
    }

    public static <T> T call(Callable<T> action, int retries, long baseDelayMs) throws Exception {
        int attempt = 0;
        while (true) {
            try {
                return action.call();
            } catch (ResourceAccessException | HttpServerErrorException e) {
                if (++attempt > retries) throw e;
            } catch (HttpClientErrorException e) {
                if (e.getStatusCode().value() != 429 || ++attempt > retries) throw e;
            }
            Thread.sleep(baseDelayMs * (1L << (attempt - 1)));
        }
    }
}
