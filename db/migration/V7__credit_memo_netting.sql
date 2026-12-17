-- 赤伝の相殺 (credit memo netting).
--
-- Japanese customers usually pay "invoice minus credit memo" in one transfer.
-- AR then clears both documents from that receipt: the invoice with an
-- INVOICE application (+) and the credit memo with a CREDIT_MEMO application,
-- stored with the credit memo's sign (-) so that, per document,
--   open_amount = total_amount - sum(applied_amount)
-- still holds, and per receipt the cash identity
--   sum(INVOICE, ON_ACCOUNT, CREDIT_MEMO) = cash applied
-- holds. A reversal carries the opposite sign, as for every other type.

ALTER TABLE ar.receipt_application
    DROP CONSTRAINT receipt_application_application_type_check,
    ADD CONSTRAINT ck_ra_type CHECK (application_type IN ('INVOICE', 'CREDIT_MEMO', 'BANK_FEE', 'WRITE_OFF', 'ON_ACCOUNT')),
    DROP CONSTRAINT ck_ra_sign,
    ADD CONSTRAINT ck_ra_sign CHECK (
        (reverses_application_id IS NULL)
        = (CASE WHEN application_type = 'CREDIT_MEMO' THEN applied_amount < 0 ELSE applied_amount > 0 END));

COMMENT ON COLUMN ar.receipt_application.applied_amount IS
    'Signed like the document it settles: positive for invoices, negative for credit memos; reversals carry the opposite sign';
