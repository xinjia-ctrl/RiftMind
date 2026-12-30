package riftmind.training;

import java.util.HashSet;
import java.util.Locale;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Transport-independent validation. Invalid commands must not reach the store. */
record BackupCommand(String account,String expected,String payload,String operation) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    boolean valid() {
        if (account == null || account.isBlank() || account.length() > 129 ||
                (expected != null && expected.length() > 36)) return false;
        return switch (String.valueOf(operation)) {
            case "read" -> expected == null && payload == null;
            case "save" -> expected != null && validSnapshot(payload);
            case "delete" -> expected != null && payload == null;
            default -> false;
        };
    }

    String key() { return account.strip().toLowerCase(Locale.ROOT); }

    private static boolean validSnapshot(String payload) {
        if (payload == null || payload.length() > 512_000) return false;
        try {
            var state = JSON.readTree(payload);
            return state.path("rows").isArray() && state.path("rows").size() <= 50
                && state.path("history").isArray() && state.path("history").size() <= 50
                && validRecords(state)
                && (!state.has("plan") || state.path("plan").isObject());
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static boolean validRecords(JsonNode state) {
        var ids = new HashSet<String>();
        var starts = new HashSet<Long>();
        for (var row : state.path("rows")) {
            if (!row.path("id").isString() || row.path("id").asString().isBlank()
                    || !ids.add(row.path("id").asString())) return false;
        }
        for (var round : state.path("history")) {
            if (round.has("queue") && (!round.path("queue").isIntegralNumber()
                    || !java.util.Set.of(0L,420L,440L).contains(round.path("queue").asLong()))) return false;
            if (!round.path("start").isIntegralNumber() || !starts.add(round.path("start").asLong())
                    || !round.path("champion").isString() || !round.path("role").isString()
                    || !round.path("metric").isString() || !round.path("results").isArray()
                    || round.path("results").size()!=3) return false;
        }
        return true;
    }
}
