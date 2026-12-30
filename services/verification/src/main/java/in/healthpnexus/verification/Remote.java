package in.healthpnexus.verification;

import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Shared settings and error handling for calls to other services. */
final class Remote {
    private Remote() {
    }

    static RestClient client(String baseUrl) {
        // HTTP/1.1: the Python service drops request bodies on an HTTP/2 upgrade.
        return RestClient.builder().baseUrl(baseUrl)
                .requestFactory(new SimpleClientHttpRequestFactory())
                .build();
    }

    /** A refusal stays a refusal; other failures never look like success. */
    static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == 401 || status == 403 || status == 404 || status == 409) {
                throw new ResponseStatusException(e.getStatusCode());
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Request failed", e);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Service unavailable", e);
        }
    }
}
