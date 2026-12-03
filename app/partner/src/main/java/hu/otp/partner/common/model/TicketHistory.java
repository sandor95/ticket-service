package hu.otp.partner.common.model;

import java.time.Instant;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "TICKET_HISTORY")
public class TicketHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Long id;

    @Column(name = "TICKET_ID")
    private Long ticketId;

    @Column(name = "EVENT_ID")
    private Long eventId;

    @Column(name = "SEAT_CODE")
    private String seatCode;

    @Column(name = "TRANSACTION_ID")
    private String transactionId;

    @Column(name = "CALLER")
    private String caller;

    @Column(name = "ACTION")
    @Enumerated(EnumType.STRING)
    private TicketAction action;

    @Column(name = "REASON")
    private String reason;

    @Column(name = "CREATED_AT", insertable = false, updatable = false)
    private Instant createdAt;
}
