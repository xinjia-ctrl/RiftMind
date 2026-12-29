package riftmind;

import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class PlannerTest {
    @Test void cooldownAndRecovery() {
        var time=new AtomicLong();
        var circuit=new ModelCircuit(time::get);
        circuit.failed(); circuit.failed();
        assertTrue(circuit.available());
        circuit.failed();
        assertFalse(circuit.available());
        time.addAndGet(30_000_000_000L);
        assertTrue(circuit.available());
        circuit.failed();
        assertFalse(circuit.available());
        time.addAndGet(30_000_000_000L);
        circuit.success();
        circuit.failed();
        assertTrue(circuit.available());
        var calls=new AtomicInteger();
        var cloud=new DeepSeek(null,null,body->{
            calls.incrementAndGet();
            return new DeepSeek.Reply(503,"");
        });
        for (int i=0;i<4;i++) assertFalse(cloud.complete("",Map.of(),40).error().isEmpty());
        assertEquals(3,calls.get());
    }

    @Test void onlyAllowedLabels() {
        for (String reply:List.of("出装,出装","我方·赵信","出装,未知","出装,","连招,出装,打法,团战,符文")) {
            var local=new LocalPlanner((q,choices)->reply);
            assertTrue(local.plan("问题",List.of("我方·赵信","连招","出装","打法","团战","符文")).isEmpty());
        }
        var calls=new AtomicInteger();
        var local=new LocalPlanner((q,choices)->{calls.incrementAndGet(); throw new java.net.http.HttpTimeoutException("timeout");});
        for (int i=0;i<4;i++) assertTrue(local.plan("问题",List.of("连招")).isEmpty());
        assertEquals(3,calls.get());
    }

    @Test void contextHintsRespectExplicitIntent() {
        assertEquals("连招",CoachPlan.impliedTool("平a怎么挑飞敌人"));
        assertEquals("团战",CoachPlan.impliedTool("如何切入后排"));
        assertEquals("",CoachPlan.impliedTool("切后排出什么装备"));
    }

    @Test void isolatedQueries() throws Exception {
        var env=new MockEnvironment();
        try(var store=new CatalogStore(env)) {
            var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
            var local=new LocalPlanner((q,choices)->"出装,连招");
            var cloud=new DeepSeek(null,null,body->{throw new AssertionError("unexpected cloud call");});
            var coach=new Coach(store,kb,new CoachModel(cloud,local));
            var queries=new ArrayList<String>();
            coach.ask(new Coach.Question("赵信连招怎么接，然后出装买什么",null),false).publish((type,obj)->{
                if (type.equals("query")) queries.add(((CoachQuery)obj).rewritten());
            });
            assertEquals(2,queries.size());
            assertTrue(queries.get(0).contains("买什么") && !queries.get(0).contains("连招"),queries.toString());
            assertTrue(queries.get(1).contains("怎么接") && !queries.get(1).contains("出装"));
        }
    }
}
