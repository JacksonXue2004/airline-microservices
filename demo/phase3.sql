CREATE DATABASE demo_fare;
CREATE USER 'demo_fare'@'%' IDENTIFIED BY 'local_fare';
GRANT ALL ON demo_fare.* TO 'demo_fare'@'%';
CREATE DATABASE demo_inventory;
CREATE USER 'demo_inventory'@'%' IDENTIFIED BY 'local_inventory';
GRANT ALL ON demo_inventory.* TO 'demo_inventory'@'%';
CREATE DATABASE demo_booking;
CREATE USER 'demo_booking'@'%' IDENTIFIED BY 'local_booking';
GRANT ALL ON demo_booking.* TO 'demo_booking'@'%';
