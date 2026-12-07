package com.yu.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TicketEmailRepository {
    public record Email(UUID id,String recipient,String document) {}
    private final JdbcTemplate db;
    public TicketEmailRepository(JdbcTemplate db) { this.db=db; }
    public void enqueue(Email email) {
        try {
            db.update("INSERT INTO ticket_email(booking_id,recipient,document) VALUES (?,?,?)",
                    email.id(),email.recipient(),email.document());
        } catch (DuplicateKeyException alreadyQueued) {
            // Kafka may redeliver after the insert commits but before its offset commits.
        }
    }
    public List<Email> ready() {
        return db.query("""
                SELECT booking_id,recipient,document FROM ticket_email
                WHERE sent=false AND next_attempt<=CURRENT_TIMESTAMP ORDER BY next_attempt LIMIT 20
                """,(rs,n)->new Email(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)));
    }
    public void sent(UUID id) { db.update("UPDATE ticket_email SET sent=true WHERE booking_id=?",id); }
    public void defer(UUID id) {
        db.update("UPDATE ticket_email SET next_attempt=DATEADD('SECOND',15,CURRENT_TIMESTAMP) WHERE booking_id=?",id);
    }
}
