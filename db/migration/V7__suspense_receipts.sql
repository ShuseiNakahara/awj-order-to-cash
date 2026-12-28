-- =============================================================================
-- V7: 目的が不明な入金 (仮受金) を、前受金と区別して記録する。
--   目的が判明したら、SUSPENSE の行を取り消し、正しい種別の行を追加する。
--   消込は追加専用のため、記録済みの ON_ACCOUNT の行は変更しない。
--   V7 より前の ON_ACCOUNT には、仮受金が含まれる可能性がある。
-- =============================================================================
ALTER TABLE ar.receipt_application
DROP CONSTRAINT receipt_application_application_type_check,
DROP CONSTRAINT ck_ra_invoice,
ADD CONSTRAINT receipt_application_application_type_check CHECK (
    application_type IN
    ('INVOICE', 'CREDIT_MEMO', 'BANK_FEE', 'WRITE_OFF', 'ON_ACCOUNT', 'SUSPENSE')
),
ADD CONSTRAINT ck_ra_invoice CHECK (
    (application_type IN ('ON_ACCOUNT', 'SUSPENSE')) = (invoice_id IS NULL)
);

COMMENT ON COLUMN ar.receipt_application.application_type IS
'消込の種別。ON_ACCOUNT は前受金 (商品を渡す前に受け取った代金)、SUSPENSE は仮受金 (目的が不明な入金)。'
'どちらも請求書を参照しない。V7 より前の ON_ACCOUNT には、仮受金が含まれる可能性がある。';
