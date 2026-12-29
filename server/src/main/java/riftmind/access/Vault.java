package riftmind.access;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Per-account keys live only in the login session. The password verifier is never an encryption key. */
public final class Vault {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKey encryption, lookup;
    private final UUID owner;

    Vault(UUID owner, String password, byte[] salt, int rounds) throws GeneralSecurityException {
        this.owner = owner;
        byte[] domain = "RiftMind/vault/v1".getBytes(UTF_8);
        var spec = new PBEKeySpec(password.toCharArray(),
            ByteBuffer.allocate(domain.length+salt.length).put(domain).put(salt).array(), rounds, 256);
        try {
            byte[] master = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(master,"HmacSHA256"));
                encryption = new SecretKeySpec(mac.doFinal("workspace".getBytes(UTF_8)),"AES");
                lookup = new SecretKeySpec(mac.doFinal("lookup".getBytes(UTF_8)),"HmacSHA256");
            } finally { Arrays.fill(master,(byte)0); }
        } finally { spec.clearPassword(); }
    }

    public String index(String account) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(lookup);
            return HexFormat.of().formatHex(mac.doFinal(account.getBytes(UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private Cipher cipher(int mode, byte[] nonce, String field) throws GeneralSecurityException {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,encryption,new GCMParameterSpec(128,nonce));
        cipher.updateAAD(("v1/"+owner+"/"+field).getBytes(UTF_8));
        return cipher;
    }

    public String seal(String field, String value) {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        try {
            byte[] data = cipher(Cipher.ENCRYPT_MODE,nonce,field).doFinal(value.getBytes(UTF_8));
            return "v1:"+Base64.getEncoder().encodeToString(ByteBuffer.allocate(12+data.length).put(nonce).put(data).array());
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public String open(String field, String value) {
        try {
            if (!value.startsWith("v1:")) throw new IllegalArgumentException();
            byte[] data = Base64.getDecoder().decode(value.substring(3));
            if (data.length<28) throw new IllegalArgumentException();
            return new String(cipher(Cipher.DECRYPT_MODE,Arrays.copyOf(data,12),field)
                .doFinal(data,12,data.length-12),UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("账号数据无法验证，已停止读取", e);
        }
    }
}
