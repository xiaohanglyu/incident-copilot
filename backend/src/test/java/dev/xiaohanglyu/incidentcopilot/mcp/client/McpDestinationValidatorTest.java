package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.net.URI;
import java.net.UnknownHostException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class McpDestinationValidatorTest {

    private final McpDestinationValidator validator = McpServerClientFactory.createDestinationValidator(false);

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "[::1]", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254",
            "100.64.0.1", "0.0.0.0", "198.18.0.1", "224.0.0.1", "240.0.0.1", "[fd00::1]", "[fe80::1]",
            "[::ffff:10.0.0.1]", "[64:ff9b::a00:1]", "[2002:a00:1::]", "[ff02::1]", "localhost"})
    void refusesThisMachineAndReservedAddresses(String host) throws UnknownHostException {
        String url = "https://" + host + "/mcp";

        assertThat(validator.isConfigurable(url)).isFalse();
        assertThat(validator.isAllowed(URI.create(url))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "[2606:4700::1111]"})
    void acceptsPublicAddresses(String host) throws UnknownHostException {
        String url = "https://" + host + "/mcp";

        assertThat(validator.isConfigurable(url)).isTrue();
        assertThat(validator.isAllowed(URI.create(url))).isTrue();
    }

    @Test
    void savesAHostNameWithoutLookingItUp() {
        assertThat(validator.isConfigurable("https://mcp.example.invalid/mcp")).isTrue();
    }

    @Test
    void acceptsPrivateDestinationsWhenTheyAreAllowed() throws UnknownHostException {
        McpDestinationValidator lenient = McpServerClientFactory.createDestinationValidator(true);

        assertThat(lenient.isConfigurable("http://localhost:3000/mcp")).isTrue();
        assertThat(lenient.isAllowed(URI.create("http://localhost:3000/mcp"))).isTrue();
    }
}
