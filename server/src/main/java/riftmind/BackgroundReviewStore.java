package riftmind;

import java.io.IOException;
import java.nio.file.*;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;
import riftmind.BackgroundReviews.State;

/** Only publish complete snapshots. A damaged file must not be treated as an empty one. */
record BackgroundReviewStore(Path file) {
    private static final JsonMapper JSON=JsonMapper.builder().build();

    Optional<State> load() throws IOException {
        if (Files.notExists(file)) return Optional.empty();
        var saved=JSON.readValue(Files.readAllBytes(file),State.class);
        if (saved==null || saved.query()==null || saved.reports()==null) throw new IOException();
        return Optional.of(saved);
    }

    void save(State next) throws IOException {
        Files.createDirectories(file.getParent());
        var tmp=Files.createTempFile(file.getParent(),"reviews-",".tmp");
        try {
            Files.write(tmp,JSON.writeValueAsBytes(next));
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }

    void clear() throws IOException { Files.deleteIfExists(file); }
}
