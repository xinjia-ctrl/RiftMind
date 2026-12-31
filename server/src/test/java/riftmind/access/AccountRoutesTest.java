package riftmind.access;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodIntrospector;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.junit.jupiter.api.Assertions.*;

/** Include conditional controllers even when MySQL and the accounts profile are off. */
class AccountRoutesTest extends RequestMappingHandlerMapping {
    private static final Set<String> BLOCKED = Set.of(
        "GET /api/v1/background", "DELETE /api/v1/background", "POST /api/v1/background/start",
        "POST /api/v1/background/pause", "GET /api/v1/coach/metrics", "GET /api/v1/coach/agent/metrics",
        "POST /api/v1/coach/agent/evaluate", "GET /api/editor/{id}/history",
        "GET /api/editor/workflow", "POST /api/editor/workflow",
        "POST /api/editor/workflow/import", "GET /api/editor/workflow/{key}",
        "POST /api/editor/workflow/{key}/decision", "POST /api/editor/workflow/generate",
        "POST /api/editor/workflow/revise");

    @Test void everyMappingHasAnExplicitPolicy() throws Exception {
        var root = Path.of(AccountGate.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var actual = new TreeSet<String>();
        try (var files = Files.walk(root.resolve("riftmind"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var name = root.relativize(file).toString().replace(java.io.File.separatorChar, '.');
                var type = Class.forName(name.substring(0,name.length()-6),false,getClass().getClassLoader());
                if (!isHandler(type)) continue;
                var mappings = MethodIntrospector.selectMethods(type,
                    (MethodIntrospector.MetadataLookup<RequestMappingInfo>) method -> getMappingForMethod(method,type));
                for (var mapping : mappings.values()) {
                    var verbs = mapping.getMethodsCondition().getMethods();
                    assertFalse(verbs.isEmpty(), "必须限定 HTTP 方法 " + mapping);
                    for (var verb : verbs) for (var path : mapping.getPatternValues()) {
                        assertTrue(actual.add(verb + " " + path), "同一方法和路径需要单独审核 " + mapping);
                    }
                }
            }
        }
        var expected = new TreeSet<>(AccountGate.SESSION_ROUTES);
        assertTrue(Collections.disjoint(expected, BLOCKED));
        expected.addAll(BLOCKED);
        expected.addAll(Set.of("GET /","GET /index.html","POST /account/login","GET /api/v1/heroes/{id}"));
        for (var route : actual) {
            assertTrue(expected.remove(route), "请明确账号模式的访问权限 " + route);
            assertFalse(route.matches("GET /api/v1/heroes/[A-Za-z0-9]+"), "静态路径会匹配英雄详情规则 " + route);
        }
        assertTrue(expected.isEmpty(), "请移除失效路由 " + expected);
    }
}
