package jterm.store;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * A file encrypted with a single master password.
 * <p>
 * Key: PBKDF2-HMAC-SHA256 (600 000 iterations, 16-byte random salt) → 256-bit AES key.
 * Data: AES-256-GCM with a fresh 12-byte IV on every save; the header is authenticated as associated data,
 * so tampering with the file or a wrong password is detected.
 */
public class Vault {

    public static final String FORMAT = "jterm-vault";
    public static final int DEFAULT_ITERATIONS = 600_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** On-disk envelope. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Envelope {
        public String format = FORMAT;
        public int version = 1;
        public String kdf = "PBKDF2WithHmacSHA256";
        public int iterations = DEFAULT_ITERATIONS;
        public String salt;
        public String cipher = "AES/GCM/NoPadding";
        public String iv;
        public String data;

        byte[] associatedData() {
            return (format + "|" + version + "|" + kdf + "|" + iterations + "|" + salt + "|" + cipher)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    public static class WrongPasswordException extends IOException {
        public WrongPasswordException() {
            super("Wrong master password (or the file has been modified).");
        }
    }

    private final Path file;
    private SecretKey key;
    private byte[] salt;
    private int iterations = DEFAULT_ITERATIONS;

    public Vault(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    public boolean exists() {
        return Files.exists(file);
    }

    public boolean isUnlocked() {
        return key != null;
    }

    /** Sets up a new master password (for a new vault or a password change); the next {@link #write} uses it. */
    public void initialize(char[] password) throws GeneralSecurityException {
        byte[] newSalt = new byte[SALT_BYTES];
        RANDOM.nextBytes(newSalt);
        key = derive(password, newSalt, DEFAULT_ITERATIONS);
        salt = newSalt;
        iterations = DEFAULT_ITERATIONS;
    }

    /** Decrypts the vault; keeps the key for later writes. */
    public byte[] unlock(char[] password) throws IOException {
        Envelope env = Json.MAPPER.readValue(file.toFile(), Envelope.class);
        if (!FORMAT.equals(env.format) || env.version != 1) {
            throw new IOException("Unsupported file format: " + env.format + " v" + env.version);
        }
        try {
            byte[] s = Base64.getDecoder().decode(env.salt);
            SecretKey k = derive(password, s, env.iterations);
            byte[] plain = crypt(Cipher.DECRYPT_MODE, k, Base64.getDecoder().decode(env.iv), env.associatedData(),
                    Base64.getDecoder().decode(env.data));
            key = k;
            salt = s;
            iterations = env.iterations;
            return plain;
        } catch (AEADBadTagException e) {
            throw new WrongPasswordException();
        } catch (GeneralSecurityException e) {
            throw new IOException("Cannot decrypt " + file + ": " + e.getMessage(), e);
        }
    }

    /** Encrypts and writes atomically (the previous version is kept as *.bak). */
    public void write(byte[] plain) throws IOException {
        if (key == null) throw new IllegalStateException("Vault is locked");
        Envelope env = new Envelope();
        env.iterations = iterations;
        env.salt = Base64.getEncoder().encodeToString(salt);
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        env.iv = Base64.getEncoder().encodeToString(iv);
        try {
            env.data = Base64.getEncoder().encodeToString(
                    crypt(Cipher.ENCRYPT_MODE, key, iv, env.associatedData(), plain));
        } catch (GeneralSecurityException e) {
            throw new IOException("Cannot encrypt: " + e.getMessage(), e);
        }
        Json.writeAtomically(file, env);
    }

    public void lock() {
        key = null;
    }

    private static SecretKey derive(char[] password, byte[] salt, int iterations) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            byte[] raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            SecretKey k = new SecretKeySpec(raw, "AES");
            Arrays.fill(raw, (byte) 0);
            return k;
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] crypt(int mode, SecretKey key, byte[] iv, byte[] aad, byte[] input)
            throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(aad);
        return c.doFinal(input);
    }
}
