package hu.otp.ticket.service.system;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;

// NOTE: holds the row lock of a card, so core-api's payment of that card waits inside its transaction after it took the
// payment lock: a slow payment, or a payment still running when its instance dies
final class CardPause implements AutoCloseable {

    private final Connection connection;

    CardPause(String cardId) {
        try {
            connection = DriverManager.getConnection(Landscape.jdbcUrl("CORE_DEV"), "DB_ADMIN", "DB_ADMIN_123");
            connection.setAutoCommit(false);
            String sql = "SELECT AMOUNT FROM BANK_CARD WHERE CARD_ID = ? FOR UPDATE";
            try (PreparedStatement lock = connection.prepareStatement(sql)) {
                lock.setString(1, cardId);
                lock.executeQuery().close();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot lock card " + cardId, ex);
        }
    }

    @Override
    public void close() {
        try (connection) {
            connection.rollback();
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot release the card lock", ex);
        }
    }
}
