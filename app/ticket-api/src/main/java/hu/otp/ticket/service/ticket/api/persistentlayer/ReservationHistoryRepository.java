package hu.otp.ticket.service.ticket.api.persistentlayer;

import java.util.List;
import java.util.Optional;

import hu.otp.ticket.service.ticket.api.model.ReservationHistory;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReservationHistoryRepository extends JpaRepository<ReservationHistory, Long> {

    List<ReservationHistory> findByTransactionIdOrderById(String transactionId);

    Optional<ReservationHistory> findFirstByTransactionIdAndToStatusOrderByIdDesc(String transactionId,
                                                                                 ReservationStatus toStatus);
}
