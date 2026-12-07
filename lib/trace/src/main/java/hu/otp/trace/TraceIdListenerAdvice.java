package hu.otp.trace;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.amqp.core.Message;

// NOTE: wraps the container's listener invocation; its arguments are the channel and the received message, or a batch,
// which gets a new id
public class TraceIdListenerAdvice implements MethodInterceptor {

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        try (TraceIds.Scope scope = TraceIds.open(TraceIds.accept(headerOf(invocation.getArguments())))) {
            return invocation.proceed();
        }
    }

    private static String headerOf(Object[] arguments) {
        for (Object argument : arguments) {
            if (argument instanceof Message message
                    && message.getMessageProperties().getHeader(TraceIds.HEADER) instanceof String id) {
                return id;
            }
        }
        return null;
    }
}
