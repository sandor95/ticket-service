package hu.otp.ticket.service.core.api.payment;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.mapping.MapperDefaults;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface PaymentMapper {

    // NOTE: the database sets the transaction and update times
    @Mapping(target = "status", source = "status")
    @Mapping(target = "errorCode", source = "errorCode")
    @Mapping(target = "transactionTime", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    Payment toPayment(PaymentRequestDTO request, PaymentStatus status, Integer errorCode);

    PaymentStatusDTO toStatusDTO(Payment payment);
}
