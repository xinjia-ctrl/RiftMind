package riftmind;

import io.agentscope.core.message.*;
import io.agentscope.core.tool.*;
import reactor.core.publisher.Mono;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** 每次请求独立注册只读工具，所有查询共享同一份攻略快照。 */
final class CoachTools {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Toolkit toolkit = new Toolkit();
    private final Knowledge knowledge;
    private final Catalog catalog;

    CoachTools(Knowledge knowledge, Catalog catalog) {
        this.knowledge = knowledge;
        this.catalog = catalog;
        for (String kind : List.of("打法","连招","团战","出装","加点","符文","禁用","反选","对线","防抓"))
            toolkit.registerAgentTool(new Lookup(kind));
    }

    private final class Lookup implements AgentTool {
        private final String kind;
        Lookup(String kind) { this.kind = kind; }
        public String getName() { return kind; }
        public String getDescription() { return "查询当前版本的"+kind+"攻略"; }
        public boolean isReadOnly() { return true; }
        public Map<String,Object> getParameters() {
            return Map.of("type","object","properties",Map.of("query",Map.of("type","string"),
                "heroes",Map.of("type","array","items",Map.of("type","string"))),
                "required",List.of("query","heroes"));
        }
        public Mono<ToolResultBlock> callAsync(ToolCallParam input) {
            return Mono.fromCallable(() -> {
                var args = input.getInput();
                var ids = ((List<?>)args.get("heroes")).stream().map(String.class::cast).toList();
                var result = knowledge.retrieve(catalog,(String)args.get("query"),kind,ids);
                return new ToolResultBlock(input.getToolUseBlock().getId(),kind,
                    TextBlock.builder().text(JSON.writeValueAsString(result)).build());
            });
        }
    }

    Knowledge.Result lookup(String kind,String query,List<String> ids) {
        Map<String,Object> args = Map.of("query",query,"heroes",ids);
        var use = new ToolUseBlock(UUID.randomUUID().toString(),kind,args,JSON.writeValueAsString(args),Map.of());
        var call = ToolCallParam.builder().toolUseBlock(use).input(use.getInput()).build();
        var result = toolkit.callTool(call).block();
        if (result == null || result.getOutput().isEmpty() || !(result.getOutput().get(0) instanceof TextBlock text))
            throw new IllegalStateException("工具未返回攻略");
        return JSON.readValue(text.getText(),Knowledge.Result.class);
    }
}
