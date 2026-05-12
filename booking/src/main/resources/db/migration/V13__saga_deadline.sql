ALTER TABLE saga_instance ADD COLUMN deadline_at timestamptz NOT NULL DEFAULT now() + interval '60 seconds';
CREATE INDEX saga_deadline_idx ON saga_instance (deadline_at)
  WHERE state IN ('STARTED', 'DEBIT_PENDING', 'DEBITED', 'COMPENSATING');
