#!/bin/bash
# MySQL image ye script sirf pehli baar (khaali data volume par) chalata hai.
# order-service ka database aur user; password .env se (ORDER_DB_PASSWORD).
set -e

# SQL string ke liye escape: \ -> \\ aur ' -> ''
order_pw=${ORDER_DB_PASSWORD//\\/\\\\}
order_pw=${order_pw//\'/\'\'}

MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS order_db;
CREATE USER IF NOT EXISTS 'order_user'@'%' IDENTIFIED BY '${order_pw}';
GRANT ALL PRIVILEGES ON order_db.* TO 'order_user'@'%';
SQL

echo "order_db and order_user ready"
