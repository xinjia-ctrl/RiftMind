package riftmind;

import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import riftmind.DeepSeek.*;

@RestController
final class DeepSeekController {
    private final DeepSeek model;

    DeepSeekController(DeepSeek model) { this.model=model; }

    @PostMapping(value="/api/v1/deepseek",consumes="application/json")
    public Answer generate(@RequestBody Input input,HttpServletRequest request) {
        CloudAccess.checkOrigin(request);
        return model.ask(input);
    }
}
