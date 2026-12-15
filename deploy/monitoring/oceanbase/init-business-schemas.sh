#!/usr/bin/env bash
set -eu

wait_for_tenant() {
    attempt=0
    while [ "$attempt" -lt 120 ]; do
        if obclient -h onecard-oceanbase -u root@onecard -P 2881 --connect-timeout=3 -N -e 'SELECT 1' >/dev/null 2>&1; then
            return
        fi
        attempt=$((attempt + 1))
        sleep 5
    done

    printf '%s\n' 'OceanBase tenant onecard did not become ready.' >&2
    exit 1
}

configure_schema() {
    schema="$1"
    user_prefix="$2"
    app_password="$3"
    migration_password="$4"

    case "$app_password" in
        *[!0-9a-f]*|'')
            printf '%s\n' "The application password for $schema must be a generated hexadecimal value." >&2
            exit 1
            ;;
    esac

    case "$migration_password" in
        *[!0-9a-f]*|'')
            printf '%s\n' "The migration password for $schema must be a generated hexadecimal value." >&2
            exit 1
            ;;
    esac

    obclient -h onecard-oceanbase -u root@onecard -P 2881 --connect-timeout=5 -e "
        CREATE DATABASE IF NOT EXISTS \`$schema\`;
        CREATE USER IF NOT EXISTS '${user_prefix}_app'@'%' IDENTIFIED BY '$app_password';
        ALTER USER '${user_prefix}_app'@'%' IDENTIFIED BY '$app_password';
        GRANT SELECT, INSERT, UPDATE, DELETE ON \`$schema\`.* TO '${user_prefix}_app'@'%';
        CREATE USER IF NOT EXISTS '${user_prefix}_migrator'@'%' IDENTIFIED BY '$migration_password';
        ALTER USER '${user_prefix}_migrator'@'%' IDENTIFIED BY '$migration_password';
        GRANT ALL PRIVILEGES ON \`$schema\`.* TO '${user_prefix}_migrator'@'%';
    "
}

wait_for_tenant

configure_schema onecard_account onecard_account "$ACCOUNT_DB_PASSWORD" "$ACCOUNT_DB_MIGRATION_PASSWORD"
configure_schema onecard_transaction onecard_transaction "$TRANSACTION_DB_PASSWORD" "$TRANSACTION_DB_MIGRATION_PASSWORD"
configure_schema onecard_payment_adapter onecard_payment_adapter "$PAYMENT_ADAPTER_DB_PASSWORD" "$PAYMENT_ADAPTER_DB_MIGRATION_PASSWORD"
configure_schema onecard_clearing onecard_clearing "$CLEARING_DB_PASSWORD" "$CLEARING_DB_MIGRATION_PASSWORD"
configure_schema onecard_notification onecard_notification "$NOTIFICATION_DB_PASSWORD" "$NOTIFICATION_DB_MIGRATION_PASSWORD"
configure_schema onecard_risk onecard_risk "$RISK_DB_PASSWORD" "$RISK_DB_MIGRATION_PASSWORD"
configure_schema onecard_access onecard_access "$ACCESS_DB_PASSWORD" "$ACCESS_DB_MIGRATION_PASSWORD"
configure_schema onecard_device onecard_device "$DEVICE_DB_PASSWORD" "$DEVICE_DB_MIGRATION_PASSWORD"
