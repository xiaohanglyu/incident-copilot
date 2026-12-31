package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.mcp.config.McpProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpCredentialEncryptorTest {

    private static final McpConnectionSecrets SECRETS = new McpConnectionSecrets(null, null, "ann", "päss-1",
            Map.of("x-key", "hidden-1"));

    private final McpCredentialEncryptor encryptor = createEncryptor((byte) 1);

    @Test
    void readsBackWhatItEncrypted() {
        byte[] encrypted = encryptor.encrypt(SECRETS);

        assertThat(encryptor.decrypt(encrypted)).isEqualTo(SECRETS);
        assertThat(new String(encrypted, StandardCharsets.ISO_8859_1)).doesNotContain("ann", "hidden-1");
    }

    @Test
    void neverEncryptsTheSameSecretsToTheSameBytes() {
        assertThat(encryptor.encrypt(SECRETS)).isNotEqualTo(encryptor.encrypt(SECRETS));
    }

    @Test
    void refusesChangedBytesAndAnotherKey() {
        byte[] encrypted = encryptor.encrypt(SECRETS);

        assertThatThrownBy(() -> createEncryptor((byte) 2).decrypt(encrypted)).isInstanceOf(IllegalStateException.class);

        encrypted[encrypted.length - 1] ^= 1;
        assertThatThrownBy(() -> encryptor.decrypt(encrypted)).isInstanceOf(IllegalStateException.class);
    }

    private static McpCredentialEncryptor createEncryptor(byte firstKeyByte) {
        byte[] key = new byte[32];
        key[0] = firstKeyByte;
        return new McpCredentialEncryptor(new McpProperties(Base64.getEncoder().encodeToString(key), false),
                JsonMapper.builder().build());
    }
}
