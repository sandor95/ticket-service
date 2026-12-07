package hu.otp.trace;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;

public class TraceIdMessagePostProcessor implements MessagePostProcessor {

    @Override
    public Message postProcessMessage(Message message) {
        String id = TraceIds.current();
        if (id != null) {
            message.getMessageProperties().setHeader(TraceIds.HEADER, id);
        }
        return message;
    }
}
