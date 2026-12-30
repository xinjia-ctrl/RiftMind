package riftmind.training;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import riftmind.access.AccountGate;

@RestController
final class TrainingBackupController {
    private final BackupStores stores;

    TrainingBackupController(BackupStores stores) { this.stores=stores; }

    @PostMapping(value="/api/v1/training/backup", consumes="application/json")
    ResponseEntity<BackupStore.Snapshot> backup(HttpServletRequest http, @RequestBody BackupCommand request)
            throws SQLException {
        String host = "127.0.0.1:" + http.getLocalPort();
        if (!"127.0.0.1".equals(http.getRemoteAddr()) || !host.equals(http.getHeader("Host"))
                || !("http://" + host).equals(http.getHeader("Origin"))
                || !"1".equals(http.getHeader("X-RiftMind-Training")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var target=stores.resolve(AccountGate.backupPath(http),AccountGate.vault(http));
        if (target == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (!request.valid()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var result=target.access(request.key(),request.expected(),request.payload());
        if (result == null) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
