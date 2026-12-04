package hu.otp.ticket.service.core.api.persistentlayer;

import java.util.Optional;

import hu.otp.ticket.service.core.api.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByPaymentTransactionId(String paymentTransactionId);

    @Query(value = "SELECT * FROM PAYMENT WHERE PAYMENT_TRANSACTION_ID = :transactionId FOR UPDATE", nativeQuery = true)
    Optional<Payment> findForUpdate(@Param("transactionId") String transactionId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO PAYMENT (USER_ID, CARD_ID, AMOUNT, CURRENCY, PAYMENT_TRANSACTION_ID, ERROR_CODE, STATUS,
                                 TRANSACTION_TIME, UPDATED_AT)
            VALUES (:#{#payment.userId}, :#{#payment.cardId}, :#{#payment.amount}, :#{#payment.currency?.name()},
                    :#{#payment.paymentTransactionId}, :#{#payment.errorCode}, :#{#payment.status.name()}, NOW(), NOW())
            """, nativeQuery = true)
    int insert(@Param("payment") Payment payment);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE PAYMENT SET STATUS = 'REFUNDED', UPDATED_AT = NOW()
            WHERE PAYMENT_TRANSACTION_ID = :transactionId AND STATUS = 'PAID'
            """, nativeQuery = true)
    int markRefunded(@Param("transactionId") String transactionId);
}
