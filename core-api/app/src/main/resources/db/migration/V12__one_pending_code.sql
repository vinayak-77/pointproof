-- Retire ambiguous histories, including older codes left behind after a successful login.
UPDATE email_code AS pending SET used_at = now()
WHERE pending.used_at IS NULL AND EXISTS (
    SELECT 1 FROM email_code AS other
    WHERE other.email = pending.email AND other.id <> pending.id
      AND other.created_at >= pending.created_at
);

CREATE UNIQUE INDEX email_code_pending ON email_code (email) WHERE used_at IS NULL;
