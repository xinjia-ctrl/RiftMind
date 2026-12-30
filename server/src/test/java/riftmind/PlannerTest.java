package riftmind;

import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class PlannerTest {
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RIFTMIND_TEST_QWEN",matches="true")
    void liveQwen() throws Exception {
        var planner=LocalPlanner.loopback();
        var tools=List.of("出装","连招","团战","打法");
        int valid=0, hits=0;
        for (String intent:tools) {
            var labels=planner.plan("赵信的"+intent+"是什么",tools);
            System.out.println("Qwen smoke "+intent+" -> "+labels);
            if (!labels.isEmpty()) valid++;
            if (labels.equals(List.of(intent))) hits++;
        }
        assertEquals(tools.size(),valid,"本机规划未返回合法工具");
        assertTrue(hits>=3,"至少三题应精确命中指定工具");
        var env=new MockEnvironment();
        try (var store=new CatalogStore(env)) {
            var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
            var coach=new Coach(store,kb,new CoachModel(null,planner));
            for (String intent:tools) {
                var selected=new ArrayList<String>();
                coach.ask(new Coach.Question("赵信的"+intent+"是什么",null),false).publish((type,obj)->{
                    if (type.equals("tool")) selected.add((String)obj);
                    if (type.equals("plan")) System.out.println("Coach smoke "+intent+" -> "+obj);
                });
                assertEquals(List.of(intent),selected);
            }
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RIFTMIND_TEST_QWEN",matches="true")
    void evaluateQwen() throws Exception {
        var env=new MockEnvironment();
        try (var store=new CatalogStore(env)) {
            var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
            CoachRoutingEvaluation.run(store,kb,LocalPlanner.loopback());
        }
    }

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
        assertEquals(new CloudUsage.Totals(3,3,3,0,0,0,0,0),cloud.usage());
    }

    @Test void reportUsageOnEmptyAndSuccessfulResponses() {
        var calls=new AtomicInteger();
        var cloud=new DeepSeek(null,null,body->new DeepSeek.Reply(200,"""
            {"choices":[{"message":{"content":"%s"}}],
             "usage":{"prompt_tokens":17,"completion_tokens":4,"prompt_cache_hit_tokens":11}}
            """.formatted(calls.incrementAndGet()==1 ? "" : "OK")));
        cloud.complete("test",Map.of(),16);
        cloud.complete("test",Map.of(),16);
        assertEquals(new CloudUsage.Totals(2,1,0,34,8,22,12,0),cloud.usage());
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

    @Test void colloquialStageAndBuildIntents() {
        var pair=new Coach.Context("Gnar","Camille",null);
        var solo=new Coach.Context("Gnar",null,null);
        assertEquals(List.of("对线 · 六级","对线 · 撤退"),CoachPlan.build("解锁大招后何时停止追击",pair,false,List.of()).steps());
        assertEquals(List.of("对线 · 三级"),CoachPlan.build("三个小技能齐了要换血吗",pair,false,List.of()).steps());
        assertEquals(List.of("加点"),CoachPlan.build("技能点怎么分配",solo,false,List.of()).steps());
        assertEquals(List.of("出装"),CoachPlan.build("五打五防守购物清单",solo,false,List.of()).steps());
        assertEquals("团战",CoachPlan.impliedTool("五人抱团怎么站位"));
        assertEquals(List.of("连招"),CoachPlan.build("追击时怎么连招",solo,false,List.of()).steps());
    }

    @Test void localProposalCannotOverrideGuideEvidence() {
        var ctx=new Coach.Context("Camille",null,null);
        var proposal=List.of("团战");
        assertEquals(List.of("连招"),CoachPlan.build("第二脚怎么踢",ctx,false,proposal,false,
            ()->Optional.of("连招"),true).steps());
        assertEquals(proposal,CoachPlan.build("怎么配合",ctx,false,proposal,false,Optional::empty,true).steps());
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
