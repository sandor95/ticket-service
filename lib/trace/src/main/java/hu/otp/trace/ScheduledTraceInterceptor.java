package hu.otp.trace;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;

public class ScheduledTraceInterceptor implements MethodInterceptor {

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        try (TraceIds.Scope scope = TraceIds.open(TraceIds.newId())) {
            return invocation.proceed();
        }
    }
}
