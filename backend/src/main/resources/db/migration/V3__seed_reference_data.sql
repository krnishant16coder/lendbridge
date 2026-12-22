-- =====================================================================
-- LendBridge V3 - Reference data and default system settings
-- =====================================================================

INSERT INTO roles (id, name) VALUES
    (1, 'ADMIN'),
    (2, 'FUNDS_PROVIDER'),
    (3, 'FUNDS_RECIPIENT');

INSERT INTO system_settings (setting_key, setting_value, description, updated_at) VALUES
    ('organization.name', 'LendBridge Financial Services', 'Organization name shown on statements and reports', CURRENT_TIMESTAMP(6)),
    ('currency.code', 'INR', 'ISO 4217 currency code used for display', CURRENT_TIMESTAMP(6)),
    ('currency.symbol', 'INR', 'Currency symbol used on statements (INR renders as the Rupee symbol)', CURRENT_TIMESTAMP(6)),
    ('due_soon_days', '30', 'Number of days used to classify upcoming dues on dashboards', CURRENT_TIMESTAMP(6)),
    ('due_reminder_days', '7', 'Notify account holders when an installment is due within this many days', CURRENT_TIMESTAMP(6)),
    ('support.email', 'support@lendbridge.local', 'Support contact shown to users', CURRENT_TIMESTAMP(6)),
    ('statement.footer', 'This statement is a system-generated record of financial transactions recorded in LendBridge. Actual movement of funds occurs outside the application.', 'Footer printed on statements', CURRENT_TIMESTAMP(6));
