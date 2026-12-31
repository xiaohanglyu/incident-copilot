package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.util.Base64;

import javax.crypto.spec.SecretKeySpec;

import dev.xiaohanglyu.incidentcopilot.mcp.config.McpProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor.CipherAlgorithm;
import org.springframework.security.crypto.encrypt.BytesEncryptor;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Encrypts connection secrets for storage with AES-GCM and a random initialization vector.
 */
@Component
public class McpCredentialEncryptor {

    private static final int INITIALIZATION_VECTOR_BYTES = 16;

    private final BytesEncryptor bytesEncryptor;
    private final JsonMapper jsonMapper;

    McpCredentialEncryptor(McpProperties properties, JsonMapper jsonMapper) {
        this.bytesEncryptor = new AesBytesEncryptor(
                new SecretKeySpec(Base64.getDecoder().decode(properties.credentialEncryptionKey()), "AES"),
                KeyGenerators.secureRandom(INITIALIZATION_VECTOR_BYTES), CipherAlgorithm.GCM);
        this.jsonMapper = jsonMapper;
    }

    public byte[] encrypt(McpConnectionSecrets secrets) {
        return bytesEncryptor.encrypt(jsonMapper.writeValueAsBytes(secrets));
    }

    /**
     * Throws {@link IllegalStateException} when the bytes were changed or encrypted with another key.
     */
    public McpConnectionSecrets decrypt(byte[] encryptedCredentials) {
        return jsonMapper.readValue(bytesEncryptor.decrypt(encryptedCredentials), McpConnectionSecrets.class);
    }
}
