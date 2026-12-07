package hu.otp.trace;

import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.amqp.autoconfigure.RabbitTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// NOTE: setAdviceChain replaces the whole chain, so a later listener retry advice must be added in this customizer.
// Spring Boot applies a ContainerCustomizer of a container type only if it is the only bean of that type: a second one
// would disable both.
@Configuration(proxyBeanMethods = false)
public class TraceAmqpConfiguration {

    @Bean
    public RabbitTemplateCustomizer traceIdRabbitTemplateCustomizer() {
        return template -> template.addBeforePublishPostProcessors(new TraceIdMessagePostProcessor());
    }

    @Bean
    public ContainerCustomizer<SimpleMessageListenerContainer> traceIdContainerCustomizer() {
        return container -> container.setAdviceChain(new TraceIdListenerAdvice());
    }
}
