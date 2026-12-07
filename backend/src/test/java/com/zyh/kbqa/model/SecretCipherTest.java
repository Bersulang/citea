package com.zyh.kbqa.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SecretCipherTest {

    private final SecretCipher cipher = new SecretCipher(new ModelProperties("test-secret-0123456789-abcdefghij"));

    @Test
    void encryptThenDecryptReturnsOriginal() {
        String key = "sk-test-密钥-1234567890";
        String enc = cipher.encrypt(key);
        assertNotEquals(key, enc);
        assertFalse(enc.contains("1234567890"));
        assertEquals(key, cipher.decrypt(enc));
    }

    @Test
    void sameInputUsesRandomIv() {
        assertNotEquals(cipher.encrypt("sk-same"), cipher.encrypt("sk-same"));
    }

    @Test
    void otherSecretCannotDecrypt() {
        String enc = cipher.encrypt("sk-abc");
        SecretCipher other = new SecretCipher(new ModelProperties("another-secret-0123456789-xyz"));
        assertThrows(IllegalArgumentException.class, () -> other.decrypt(enc));
    }

    @Test
    void tamperedCipherTextIsRejected() {
        String enc = cipher.encrypt("sk-abc");
        char last = enc.charAt(enc.length() - 2);
        String tampered = enc.substring(0, enc.length() - 2) + (last == 'A' ? 'B' : 'A') + enc.charAt(enc.length() - 1);
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt(tampered));
    }

    @Test
    void shortSecretIsRejected() {
        assertThrows(IllegalStateException.class, () -> new SecretCipher(new ModelProperties("short")));
    }
}
