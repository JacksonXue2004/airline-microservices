CREATE TABLE IF NOT EXISTS stock (flight_id BIGINT PRIMARY KEY, capacity INT NOT NULL);
CREATE TABLE IF NOT EXISTS sold_seat (booking_id CHAR(36) PRIMARY KEY);
CREATE TABLE IF NOT EXISTS seat_hold (
 booking_id CHAR(36) PRIMARY KEY, flight_id BIGINT NOT NULL, expires_at TIMESTAMP(6) NOT NULL, accepted BOOLEAN NOT NULL,
 INDEX active_stock (flight_id,expires_at), FOREIGN KEY (flight_id) REFERENCES stock(flight_id)
);
