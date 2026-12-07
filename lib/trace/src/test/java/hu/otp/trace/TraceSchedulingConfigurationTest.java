package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.aop.config.AopConfigUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.scheduling.annotation.Scheduled;

// NOTE: a real application context with the auto-proxy creator that transaction management registers (no AspectJ)
class TraceSchedulingConfigurationTest {

    @Test
    void shouldRunEachScheduledInvocationWithItsOwnId() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfiguration.class)) {
            Job job = context.getBean(Job.class);

            job.run();
            job.run();

            assertTrue(AopUtils.isAopProxy(job));
            assertEquals(2, job.ids().size());
            assertNotNull(job.ids().get(0));
            assertNotEquals(job.ids().get(0), job.ids().get(1));
            assertNull(TraceIds.current());
        }
    }

    @Import({InfrastructureAutoProxy.class, TraceSchedulingConfiguration.class, Job.class})
    static class TestConfiguration {
    }

    static class InfrastructureAutoProxy implements ImportBeanDefinitionRegistrar {

        @Override
        public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
            AopConfigUtils.registerAutoProxyCreatorIfNecessary(registry);
        }
    }

    static class Job {

        private final List<String> ids = new CopyOnWriteArrayList<>();

        @Scheduled(fixedRate = 3_600_000)
        public void run() {
            ids.add(TraceIds.current());
        }

        public List<String> ids() {
            return ids;
        }
    }
}
