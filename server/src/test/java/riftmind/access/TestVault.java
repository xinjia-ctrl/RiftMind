package riftmind.access;

import java.security.GeneralSecurityException;
import java.util.UUID;

/** Ephemeral encryption context for storage tests outside the account package. */
public final class TestVault {
    private TestVault() {}

    public static Vault create() throws GeneralSecurityException {
        return new Vault(UUID.randomUUID(), UUID.randomUUID().toString(), new byte[16], 1000);
    }
}
