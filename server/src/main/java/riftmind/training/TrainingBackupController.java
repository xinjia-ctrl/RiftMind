package riftmind.training;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
final class TrainingBackupController {
    private final TrainingBackup store;
    record Request(String account, String expected, String payload, String operation) {}

    TrainingBackupController(@Value("${RIFTMIND_REVIEW_DB:}") String path) {
        store = path.isBlank() ? null : new TrainingBackup(path);
    }

    @PostMapping(value="/api/v1/training/backup", consumes="application/json")
    ResponseEntity<TrainingBackup.Snapshot> backup(HttpServletRequest http, @RequestBody Request request)
            throws SQLException {
        String host = "127.0.0.1:" + http.getLocalPort();
        if (!"127.0.0.1".equals(http.getRemoteAddr()) || !host.equals(http.getHeader("Host"))
                || !("http://" + host).equals(http.getHeader("Origin"))
                || !"1".equals(http.getHeader("X-RiftMind-Training")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var privatePath = riftmind.access.AccountGate.backupPath(http);
        var target = privatePath == null ? store : new TrainingBackup(privatePath,riftmind.access.AccountGate.vault(http));
        if (target == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        String account = request.account();
        String payload = request.payload();
        String expected = request.expected();
        if (account == null || account.isBlank() || account.length() > 129 ||
                (expected != null && expected.length() > 36))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean valid = switch (String.valueOf(request.operation())) {
            case "read" -> expected == null && payload == null;
            case "save" -> expected != null && validSnapshot(payload);
            case "delete" -> expected != null && payload == null;
            default -> false;
        };
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var result = target.access(account.strip().toLowerCase(Locale.ROOT), expected, payload);
        if (result == null) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    private static boolean validSnapshot(String payload) {
        if (payload == null || payload.length() > 512_000) return false;
        try {
            var state = JsonMapper.builder().build().readTree(payload);
            return state.path("rows").isArray() && state.path("rows").size() <= 50
                && state.path("history").isArray() && state.path("history").size() <= 50
                && TrainingRecords.valid(state)
                && (!state.has("plan") || state.path("plan").isObject());
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
