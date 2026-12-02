-- Keep active sessions valid while removing reusable credentials from storage.
UPDATE public.refresh_tokens
SET token = encode(sha256(convert_to(token, 'UTF8')), 'hex'),
    replaced_by = CASE
        WHEN replaced_by IS NULL THEN NULL
        ELSE encode(sha256(convert_to(replaced_by, 'UTF8')), 'hex')
    END;
