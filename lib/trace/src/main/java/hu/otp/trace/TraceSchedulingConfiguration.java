package hu.otp.trace;

import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
public class TraceSchedulingConfiguration {

    // NOTE: without AspectJ only the infrastructure auto-proxy creator (registered by transaction management) runs,
    // and it applies infrastructure advisors only. The highest order puts the round's id around ShedLock's advice.
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static DefaultPointcutAdvisor scheduledTraceAdvisor() {
        AnnotationMatchingPointcut scheduledMethods = AnnotationMatchingPointcut.forMethodAnnotation(Scheduled.class);
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(scheduledMethods, new ScheduledTraceInterceptor());
        advisor.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return advisor;
    }
}
