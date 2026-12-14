-- Runs once, the first time the PostgreSQL container starts with an empty data volume.
-- One database per microservice ("database per service"): no service can read another one's tables.
CREATE DATABASE customer_db;
CREATE DATABASE restaurant_db;
CREATE DATABASE order_db;
CREATE DATABASE delivery_db;
