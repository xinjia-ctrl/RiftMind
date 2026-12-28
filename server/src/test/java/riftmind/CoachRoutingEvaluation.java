package riftmind;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

final class CoachRoutingEvaluation {
    private static final JsonMapper JSON=JsonMapper.builder().build();

    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        var coach=new Coach(store,knowledge,new CoachModel(null));
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/coach-eval.tsv"),"dataset\tdirect\tcoach\ttotal\n");
        check(coach,knowledge,"cases",48,0);
        check(coach,knowledge,"paraphrases",28,2);
        check(coach,knowledge,"routing",24,0);
    }

    private static boolean match(String actual,String expected) {
        return expected.endsWith("/") ? actual.startsWith(expected) : actual.equals(expected);
    }

    private static void check(Coach coach,Knowledge knowledge,String name,int minSize,int allowedMisses) throws Exception {
        var questions=new java.util.HashSet<String>();
        int direct=0, routed=0, total=0;
        for (String line:Files.readAllLines(Path.of("../knowledge/"+name+".tsv"))) {
            String[] parts=line.split("\t");
            assertTrue(questions.add(parts[0].strip()),"duplicate: "+parts[0]);
            var hits=knowledge.search(parts[0],Knowledge.PATCH,"",true).hits();
            String top=hits.isEmpty()?"":hits.get(0).id();
            if(match(top,parts[1])) direct++;
            var output=new ByteArrayOutputStream();
            coach.ask(new Coach.Question(parts[0],null),false).publish(new Sse(output));
            String first=null;
            boolean done=false;
            for(String event:output.toString(StandardCharsets.UTF_8).split("\n\n")){
                var fields=event.split("\ndata: ",2);
                if(fields[0].equals("event: done")) done=fields[1].strip().equals("true");
                if(fields[0].equals("event: sources") && first==null)
                    first=JSON.readTree(fields[1]).path(0).path("id").asString("");
            }
            assertTrue(done,parts[0]);
            total++;
            if(first!=null && match(first,parts[1])) routed++;
            else System.out.printf("route-miss %s expected=%s direct=%s coach=%s%n",parts[0],parts[1],top,first);
            if(parts[0].equals("青钢影第二脚怎么踢出真伤")) assertEquals("Camille/连招",first);
        }
        System.out.printf("coach-eval %s direct=%d/%d coach=%d/%d%n",name,direct,total,routed,total);
        Files.writeString(Path.of("target/coach-eval.tsv"), name+"\t"+direct+"\t"+routed+"\t"+total+"\n",
            StandardOpenOption.APPEND);
        assertTrue(total>=minSize && total-routed<=allowedMisses,name);
    }
}
