package riftmind.agent;

import io.agentscope.core.message.*;
import io.agentscope.core.tool.*;
import java.io.IOException;
import java.util.*;
import reactor.core.publisher.Mono;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;

/** Request-scoped capabilities. Game selection and all arguments stay on the server. */
public final class ReviewTools {
    private static final JsonMapper JSON=JsonMapper.builder()
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();
    public static final Map<String,String> CATALOG=Map.of(
        "胜负对比","比较胜负场均阵亡",
        "时间线","查首次阵亡和经济差，供攻略分析资源、装备和关键事件",
        "英雄攻略","结合已有证据检索攻略和练习，执行后结束取证");
    // Only the server may schedule this read-only follow-up, outside the model action list.
    public static final String VERIFY="交叉核对";
    private final Toolkit toolkit=new Toolkit();
    private final Set<String> remaining=new LinkedHashSet<>();

    @FunctionalInterface public interface Action { void collect(List<String> facts) throws IOException; }

    public ReviewTools(Action compare,Action timeline,Action guide,Action verify) {
        register("胜负对比",compare);
        register("时间线",timeline);
        register("英雄攻略",guide);
        register(VERIFY,verify);
    }

    private void register(String name,Action action) {
        if ((!CATALOG.containsKey(name) && !VERIFY.equals(name)) || !remaining.add(name)) throw new IllegalArgumentException(name);
        toolkit.registerAgentTool(new AgentTool() {
            public String getName() { return name; }
            public String getDescription() { return CATALOG.getOrDefault(name,"复用时间线核对资源、补刀和经济变化"); }
            public boolean isReadOnly() { return true; }
            public Map<String,Object> getParameters() {
                return Map.of("type","object","properties",Map.of(),"additionalProperties",false);
            }
            public Mono<ToolResultBlock> callAsync(ToolCallParam call) {
                return Mono.fromCallable(()->{
                    var facts=new ArrayList<String>();
                    action.collect(facts);
                    return new ToolResultBlock(call.getToolUseBlock().getId(),name,
                        TextBlock.builder().text(JSON.writeValueAsString(facts)).build());
                });
            }
        });
    }

    public boolean executed(String name) { return (CATALOG.containsKey(name) || VERIFY.equals(name)) && !remaining.contains(name); }

    public List<String> execute(String name) {
        if (VERIFY.equals(name) && !executed("时间线")) throw new IllegalStateException("缺少时间线");
        if (!remaining.remove(name)) throw new IllegalArgumentException("未知或重复的工具");
        var use=new ToolUseBlock(UUID.randomUUID().toString(),name,Map.of(),"{}",Map.of());
        var result=toolkit.callTool(ToolCallParam.builder().toolUseBlock(use).input(use.getInput()).build()).block();
        if (result==null || result.getOutput().isEmpty() || !(result.getOutput().get(0) instanceof TextBlock text))
            throw new IllegalStateException("缺少复盘证据");
        return List.of(JSON.readValue(text.getText(),String[].class));
    }

    public List<String> options(boolean needsTimeline) {
        if (!remaining.contains("英雄攻略")) return List.of();
        var options=new ArrayList<>(remaining);
        options.remove(VERIFY);
        if (needsTimeline && remaining.contains("时间线")) options.remove("英雄攻略");
        else if (options.size()<CATALOG.size() && !needsTimeline) options.add("结束");
        return options;
    }

    public static List<String> parsePlan(String text) {
        try {
            var items=JSON.readTree(text).path("tools");
            if (!items.isArray() || items.size()>CATALOG.size()) return List.of();
            var plan=new LinkedHashSet<String>();
            for (var item:items) {
                String tool=item.asString("");
                if (!CATALOG.containsKey(tool)) return List.of();
                plan.add(tool);
            }
            return List.copyOf(plan);
        } catch (RuntimeException ignored) { return List.of(); }
    }

    public static String decision(String raw,List<String> allowed) {
        try {
            var root=JSON.readTree(raw);
            var name=root.path("action").asString("");
            if (root.isObject() && root.size()==1 && allowed.contains(name)) return name;
        } catch (RuntimeException ignored) { }
        return "";
    }
}
