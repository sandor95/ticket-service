package hu.otp.ticket.service.core.api.persistentlayer;

import hu.otp.ticket.service.core.api.model.PaymentLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentLockRepository extends JpaRepository<PaymentLock, Long> {

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM PAYMENT_LOCK WHERE CARD_ID = :cardId AND USER_ID = :userId AND EXPIRES_AT <= NOW()",
           nativeQuery = true)
    int deleteExpiredOfCard(@Param("cardId") String cardId, @Param("userId") Long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM PAYMENT_LOCK WHERE TRANSACTION_ID = :transactionId AND EXPIRES_AT <= NOW()",
           nativeQuery = true)
    int deleteExpired(@Param("transactionId") String transactionId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO PAYMENT_LOCK (CARD_ID, USER_ID, TRANSACTION_ID, OWNER, CREATED_AT, EXPIRES_AT)
            VALUES (:#{#lock.cardId}, :#{#lock.userId}, :#{#lock.transactionId}, :#{#lock.owner}, NOW(),
                    NOW() + INTERVAL :ttlSeconds SECOND)
            """, nativeQuery = true)
    int insert(@Param("lock") PaymentLock lock, @Param("ttlSeconds") long ttlSeconds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM PAYMENT_LOCK WHERE TRANSACTION_ID = :transactionId AND OWNER = :owner", nativeQuery = true)
    int deleteOwned(@Param("transactionId") String transactionId, @Param("owner") String owner);

    @Query(value = "SELECT COUNT(*) FROM PAYMENT_LOCK WHERE TRANSACTION_ID = :transactionId AND EXPIRES_AT > NOW()",
           nativeQuery = true)
    long countActive(@Param("transactionId") String transactionId);
}
