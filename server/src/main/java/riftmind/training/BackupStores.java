package riftmind.training;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import riftmind.access.Vault;

/** Never route a private workspace to the guest database. */
@Component
final class BackupStores {
    private final BackupStore guest;

    BackupStores(@Value("${RIFTMIND_REVIEW_DB:}") String path) {
        guest=path.isBlank()?null:new TrainingBackup(path)::access;
    }

    BackupStore resolve(String privatePath,Vault vault) {
        if (privatePath==null && vault==null) return guest;
        if (privatePath==null || privatePath.isBlank() || vault==null) return null;
        return new TrainingBackup(privatePath,vault)::access;
    }
}
