package hu.otp.ticket.service.ticket.api.reservation.remote;

import hu.otp.ticket.service.core.api.client.model.PaymentRequestDTO;
import hu.otp.ticket.service.mapping.MapperDefaults;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface PaymentRequestMapper {

    @Mapping(target = "paymentTransactionId", source = "transactionId")
    PaymentRequestDTO toPaymentRequest(Reservation reservation);
}
