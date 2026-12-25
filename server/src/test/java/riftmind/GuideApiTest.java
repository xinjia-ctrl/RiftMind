package riftmind;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

public class GuideApiTest {
    @Test
    public void contract() throws Exception {
        try (var context = new org.springframework.web.context.support.AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new org.springframework.mock.web.MockServletContext());
            context.register(RiftMind.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get("/index.html")).andExpect(status().isOk());
            mvc.perform(get("/admin.html")).andExpect(status().isOk());
            if (!System.getenv().getOrDefault("RIFTMIND_DB_URL","").isBlank()) {
                mvc.perform(get("/api/v1/catalog")).andExpect(status().isOk())
                    .andExpect(header().string("X-RiftMind-Source","mysql"))
                    .andExpect(jsonPath("$.heroes").isNotEmpty());
                mvc.perform(get("/api/v1/heroes")).andExpect(status().isOk());
                mvc.perform(get("/api/v1/matchups")).andExpect(status().isOk());
                mvc.perform(get("/api/editor/DrMundo/history")).andExpect(status().isOk());
                return;
            }
            mvc.perform(get("/api/v1/catalog")).andExpect(status().isOk())
               .andExpect(header().string("X-RiftMind-Source","snapshot"))
               .andExpect(jsonPath("$.heroes.length()").value(173))
               .andExpect(jsonPath("$.matches.length()").value(100));
            mvc.perform(get("/api/editor/DrMundo/history")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/heroes").param("q","鳄鱼").param("lane","1"))
               .andExpect(jsonPath("$[0].id").value("Renekton"));
            mvc.perform(get("/api/v1/heroes").param("detailed","true"))
               .andExpect(jsonPath("$.length()").value(173));
            mvc.perform(get("/api/v1/heroes/DrMundo")).andExpect(jsonPath("$.bans[0].target").value("Aatrox"))
               .andExpect(jsonPath("$.picks[1].ours").value("Gwen"));
            mvc.perform(get("/api/v1/matchups").param("ally","Gwen").param("enemy","DrMundo"))
               .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].steps.length()").value(4));
            mvc.perform(get("/api/v1/matchups").param("ally","Gnar").param("enemy","Camille"))
               .andExpect(jsonPath("$[0].title").value("留跳躲钩索第二段"));
            mvc.perform(get("/api/v1/heroes/nobody")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/heroes").param("lane","6")).andExpect(status().isBadRequest());
        }
    }
    public static void main(String[] args) throws Exception { new GuideApiTest().contract(); }
}
