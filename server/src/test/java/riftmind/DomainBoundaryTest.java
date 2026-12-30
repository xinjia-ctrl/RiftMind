package riftmind;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.*;
import java.util.spi.ToolProvider;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Check bytecode, including fully qualified references and nested classes, with the build JDK. */
class DomainBoundaryTest {
    private static final Map<String,Set<String>> IMPORTS=Map.of(
        "riftmind.knowledge",Set.of(),
        "riftmind.agent",Set.of(),
        "riftmind.review",Set.of("riftmind.agent.ModelResult"),
        "riftmind.training",Set.of("riftmind.Jdbc","riftmind.access.AccountGate","riftmind.access.Vault"));

    private static boolean allowed(String owner,String dependency) {
        String domain=owner.substring(0,owner.lastIndexOf('.'));
        if (!IMPORTS.containsKey(domain)) return true;
        if (dependency.startsWith("riftmind.")) {
            String target=dependency.substring(0,dependency.lastIndexOf('.'));
            return target.equals(domain) || IMPORTS.get(domain).contains(dependency.split("[$]",2)[0]);
        }
        if (domain.equals("riftmind.training")) {
            if (owner.equals("riftmind.training.BackupCommand"))
                return !dependency.startsWith("java.sql.") && !dependency.startsWith("org.springframework.");
            return true;
        }
        return !dependency.startsWith("java.sql.") && !dependency.startsWith("org.springframework.")
            && !dependency.startsWith("jakarta.servlet.") && !dependency.startsWith("java.net.http.");
    }

    @Test void compiledDependencies() throws Exception {
        var classes=Path.of(Knowledge.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var output=new StringWriter();
        var errors=new StringWriter();
        int rc=ToolProvider.findFirst("jdeps").orElseThrow().run(new PrintWriter(output),new PrintWriter(errors),
            "--ignore-missing-deps","-verbose:class","-filter:none",classes.toString());
        assertEquals(0,rc,errors.toString());
        var seen=new HashSet<String>();
        var violations=new TreeSet<String>();
        for (var line:output.toString().lines().toList()) {
            var fields=line.strip().split("\\s+");
            if (fields.length<3 || !fields[0].startsWith("riftmind.") || !fields[1].equals("->")) continue;
            var domain=fields[0].substring(0,fields[0].lastIndexOf('.'));
            if (!IMPORTS.containsKey(domain)) continue;
            seen.add(domain);
            if (!allowed(fields[0],fields[2])) violations.add(fields[0]+" -> "+fields[2]);
        }
        assertEquals(IMPORTS.keySet(),seen);
        assertTrue(violations.isEmpty(),violations.toString());
    }

    @Test void rejectsReverseDependencies() {
        assertFalse(allowed("riftmind.knowledge.GuideRanking","riftmind.CoachPlan"));
        assertFalse(allowed("riftmind.agent.ReviewTools","riftmind.DeepSeek"));
        assertFalse(allowed("riftmind.review.ReviewExecution$Session","riftmind.agent.ReviewTools"));
        assertFalse(allowed("riftmind.training.BackupCommand","java.sql.Connection"));
        assertTrue(allowed("riftmind.training.TrainingBackup","riftmind.Jdbc$Work"));
    }
}
