CREATE TABLE IF NOT EXISTS booking (
 id CHAR(36) PRIMARY KEY, user_id BIGINT NOT NULL, request_key CHAR(36) NOT NULL,
 flight_id BIGINT NOT NULL, flight_number VARCHAR(20) NOT NULL, departure VARCHAR(40) NOT NULL,
 quote_id CHAR(36) NOT NULL, fare_usd DECIMAL(10,2) NOT NULL, initial_seats INT NOT NULL,
 quote_until TIMESTAMP(6) NOT NULL, expires_at TIMESTAMP(6) NOT NULL, state VARCHAR(16) NOT NULL,
 UNIQUE KEY booking_request (user_id,request_key)
);
CREATE TABLE IF NOT EXISTS ticket_delivery (
 booking_id CHAR(36) PRIMARY KEY, recipient VARCHAR(320) NOT NULL,
 published BOOLEAN NOT NULL DEFAULT FALSE, INDEX(published),
 FOREIGN KEY (booking_id) REFERENCES booking(id)
);
