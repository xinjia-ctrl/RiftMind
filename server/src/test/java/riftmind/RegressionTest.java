package riftmind;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class RegressionTest {
    @Test void retrieval() throws Exception { RetrievalEvaluation.main(new String[0]); }
    @Test void streaming() throws Exception { SseLifecycleTest.main(new String[0]); }
    @Test void correlation() throws Exception { TraceCorrelationTest.main(new String[0]); }
    @Test void cancellation() throws Exception { DeepSeekCancellationTest.main(new String[0]); }
    @Test void concurrency() { WebConcurrencyConfigurationTest.main(new String[0]); }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_TEST_REDIS_PORT",matches="[0-9]+")
    void redis() throws Exception {
        ReviewRedisTest.main(new String[]{System.getenv("RIFTMIND_TEST_REDIS_PORT")});
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_RERANK_OUTPUT",matches=".+")
    void rerank() throws Exception {
        RerankEvaluation.main(new String[]{"../.knowledge/env/bin/python", "../.knowledge/model",
            System.getenv("RIFTMIND_RERANK_OUTPUT")});
    }
}
