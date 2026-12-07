package hu.otp.ticket.service.core.api.persistentlayer;

import java.math.BigDecimal;
import java.util.Optional;

import hu.otp.ticket.service.core.api.model.BankCard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface BankCardRepository extends JpaRepository<BankCard, Long> {

    Optional<BankCard> findByCardId(String cardId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE BANK_CARD SET AMOUNT = AMOUNT - :amount WHERE CARD_ID = :cardId AND AMOUNT >= :amount",
           nativeQuery = true)
    int debit(@Param("cardId") String cardId, @Param("amount") BigDecimal amount);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE BANK_CARD SET AMOUNT = AMOUNT + :amount WHERE CARD_ID = :cardId", nativeQuery = true)
    int credit(@Param("cardId") String cardId, @Param("amount") BigDecimal amount);
}
