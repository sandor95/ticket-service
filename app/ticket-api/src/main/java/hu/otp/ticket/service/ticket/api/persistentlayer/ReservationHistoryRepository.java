package hu.otp.ticket.service.ticket.api.persistentlayer;

import java.util.List;

import hu.otp.ticket.service.ticket.api.model.ReservationHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReservationHistoryRepository extends JpaRepository<ReservationHistory, Long> {

    List<ReservationHistory> findByTransactionIdOrderById(String transactionId);
}
