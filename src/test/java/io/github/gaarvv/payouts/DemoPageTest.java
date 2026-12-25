package io.github.gaarvv.payouts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DemoPageTest extends ApiTest {

    @ParameterizedTest
    @ValueSource(strings = {"/", "/style.css", "/app.js", "/notes.js", "/rosette.js", "/icon.svg", "/fonts/anek.woff2",
            "/fonts/anek-rupee.woff2"})
    void servesTheDemoPage(String path) {
        var response = http.get().uri(path).retrieve().toEntity(byte[].class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotEmpty();
    }
}
