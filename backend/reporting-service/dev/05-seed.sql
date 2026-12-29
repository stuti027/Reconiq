-- Loads sample-data-file/sample_data.json (197 events) into the dev database.
--
-- ingestion.raw_transaction_events: one row per event, columns filled the way Phase 1's IngestionController does.
--   raw_payload is the original event JSON (Phase 1 stores its own re-serialisation of the same event).
-- normalization.canonical_transactions: built from those rows with Phase 2's rules (NormalizationRules,
--   status-mapping.csv). Every sample event passes Phase 2's parser, so all 197 get a canonical row.
-- investigation.cases: 5 hand-made cases covering every stage and result the dashboard shows.
--
-- Times: ingested_at is fixed; processed_at is 1-4 s later, so normalization latency has known values.
-- Case times are relative to now(), so "failed in the last 24 h" and the delivery backlog age stay meaningful.

\set sample `cat /seed/sample_data.json`

CREATE TEMP TABLE sample_events AS
SELECT e.value AS event, e.ordinality AS n
FROM jsonb_array_elements((:'sample')::jsonb -> 'events') WITH ORDINALITY AS e(value, ordinality);

-- Phase 1
INSERT INTO ingestion.raw_transaction_events (
    event_id, event_type, source, event_timestamp,
    transaction_id, reference_id, settlement_id, amount_value, amount_currency,
    status, transaction_type, merchant_id, customer_id, description,
    raw_payload, ingested_at)
SELECT
    event ->> 'event_id',
    event ->> 'event_type',
    event ->> 'source',
    (event ->> 'event_timestamp')::timestamptz,
    t ->> 'transaction_id',
    t ->> 'reference_id',
    t ->> 'settlement_id',
    (t -> 'amount' ->> 'value')::numeric,
    t -> 'amount' ->> 'currency',
    t ->> 'status',
    t ->> 'transaction_type',
    t ->> 'merchant_id',
    t ->> 'customer_id',
    t ->> 'description',
    event,
    TIMESTAMPTZ '2026-11-13 15:50:00+00' + n * INTERVAL '2 seconds'
FROM sample_events, LATERAL (SELECT event -> 'data' -> 'transaction' AS t) tx
ORDER BY n;

-- Phase 2: clean() = trim, blank -> null; cleanUpper() = clean + upper-case;
-- reference_key = upper-case reference with everything except A-Z and 0-9 removed; unmapped status -> UNKNOWN.
INSERT INTO normalization.canonical_transactions (
    event_id, transaction_id, source, event_timestamp, reference_id, reference_key,
    transaction_type, amount_value, amount_currency, status, canonical_status,
    merchant_id, customer_id, settlement_id, description, processed_at)
SELECT
    NULLIF(btrim(r.event_id), ''),
    NULLIF(btrim(r.transaction_id), ''),
    upper(NULLIF(btrim(r.source), '')),
    r.event_timestamp,
    NULLIF(btrim(r.reference_id), ''),
    NULLIF(regexp_replace(upper(coalesce(btrim(r.reference_id), '')), '[^A-Z0-9]', '', 'g'), ''),
    upper(NULLIF(btrim(r.transaction_type), '')),
    r.amount_value,
    upper(NULLIF(btrim(r.amount_currency), '')),
    NULLIF(btrim(r.status), ''),
    coalesce(m.canonical_status, 'UNKNOWN'),
    NULLIF(btrim(r.merchant_id), ''),
    NULLIF(btrim(r.customer_id), ''),
    NULLIF(btrim(r.settlement_id), ''),
    NULLIF(btrim(r.description), ''),
    r.ingested_at + ((r.id % 4) + 1) * INTERVAL '1 second'
FROM ingestion.raw_transaction_events r
LEFT JOIN (VALUES
    ('PAYMENT_GATEWAY', 'SUCCESS', 'COMPLETED'),
    ('PAYMENT_GATEWAY', 'FAILED',  'FAILED'),
    ('BANK',            'SETTLED', 'COMPLETED'),
    ('BANK',            'FAILED',  'FAILED')
) AS m(source, raw_status, canonical_status)
    ON m.source = upper(btrim(r.source)) AND m.raw_status = upper(btrim(r.status))
ORDER BY r.id;

-- Phase 4: one case per situation the dashboard must show.
--   seed-fee-001    PHASE_3  DELIVERED          RESOLVED        1 pass
--   seed-split-001  PHASE_3  DELIVERED          RESOLVED        2 passes
--   seed-curr-001   PHASE_3  AWAITING_DELIVERY  LOW_CONFIDENCE  Phase 5 answered 503 twice
--   seed-anom-001   PHASE_6  DELIVERED          FAILED          LLM_OUTPUT_INVALID, finished 1 h ago
--   seed-new-001    PHASE_3  RECEIVED           (no result yet)
INSERT INTO investigation.cases (
    case_id, source_phase, transaction_ids, context, content_hash, status,
    received_at, pickup_count, result, failure_reason, finished_at, updated_at,
    delivery_attempts, next_delivery_at, last_error, delivered_at)
VALUES
(
    'seed-fee-001', 'PHASE_3', '["TXN-FEE-001", "BANK-FEE-001"]', '{}', 'seed-fee-001', 'DELIVERED',
    now() - INTERVAL '2 days', 1,
    jsonb_build_object(
        'schema_version', 1, 'case_id', 'seed-fee-001', 'source_phase', 'PHASE_3',
        'transaction_ids', '["TXN-FEE-001", "BANK-FEE-001"]'::jsonb, 'status', 'RESOLVED',
        'root_cause', 'Bank settled 4925.00 against a 5000.00 gateway payment: a 75.00 processing fee was deducted at settlement.',
        'cited_evidence', '[{"kind": "transaction", "ref_id": "evt_gw_fee_001"}, {"kind": "transaction", "ref_id": "evt_bank_fee_001"}]'::jsonb,
        'examined_evidence', '[{"kind": "transaction", "ref_id": "evt_gw_fee_001"}, {"kind": "transaction", "ref_id": "evt_bank_fee_001"}]'::jsonb,
        'failure_reason', NULL, 'attempts', 1, 'model', 'gemini-3.8-flash',
        'investigated_at', to_char((now() - INTERVAL '2 days' + INTERVAL '9 minutes') AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')),
    NULL, now() - INTERVAL '2 days' + INTERVAL '9 minutes', now() - INTERVAL '2 days' + INTERVAL '9 minutes 1 second',
    1, NULL, NULL, now() - INTERVAL '2 days' + INTERVAL '9 minutes 1 second'
),
(
    'seed-split-001', 'PHASE_3', '["TXN-SPLIT-001"]', '{}', 'seed-split-001', 'DELIVERED',
    now() - INTERVAL '1 day', 1,
    jsonb_build_object(
        'schema_version', 1, 'case_id', 'seed-split-001', 'source_phase', 'PHASE_3',
        'transaction_ids', '["TXN-SPLIT-001"]'::jsonb, 'status', 'RESOLVED',
        'root_cause', 'The 10000.00 gateway payment was settled by the bank in two parts (6000.00 + 4000.00) under settlement SET-SPLIT-001.',
        'cited_evidence', '[{"kind": "transaction", "ref_id": "evt_gw_split_001"}, {"kind": "transaction", "ref_id": "evt_bank_split_001a"}, {"kind": "transaction", "ref_id": "evt_bank_split_001b"}]'::jsonb,
        'examined_evidence', '[{"kind": "transaction", "ref_id": "evt_gw_split_001"}, {"kind": "transaction", "ref_id": "evt_bank_split_001a"}, {"kind": "transaction", "ref_id": "evt_bank_split_001b"}, {"kind": "past_case", "ref_id": "seed-fee-001"}]'::jsonb,
        'failure_reason', NULL, 'attempts', 2, 'model', 'gemini-3.8-flash',
        'investigated_at', to_char((now() - INTERVAL '1 day' + INTERVAL '12 minutes') AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')),
    NULL, now() - INTERVAL '1 day' + INTERVAL '12 minutes', now() - INTERVAL '1 day' + INTERVAL '12 minutes 2 seconds',
    1, NULL, NULL, now() - INTERVAL '1 day' + INTERVAL '12 minutes 2 seconds'
),
(
    'seed-curr-001', 'PHASE_3', '["TXN-CURR-001", "BANK-CURR-001"]', '{}', 'seed-curr-001', 'AWAITING_DELIVERY',
    now() - INTERVAL '40 minutes', 1,
    jsonb_build_object(
        'schema_version', 1, 'case_id', 'seed-curr-001', 'source_phase', 'PHASE_3',
        'transaction_ids', '["TXN-CURR-001", "BANK-CURR-001"]'::jsonb, 'status', 'LOW_CONFIDENCE',
        'root_cause', NULL,
        'cited_evidence', '[]'::jsonb,
        'examined_evidence', '[{"kind": "transaction", "ref_id": "evt_gw_curr_001"}, {"kind": "transaction", "ref_id": "evt_bank_curr_001"}]'::jsonb,
        'failure_reason', NULL, 'attempts', 2, 'model', 'gemini-3.8-flash',
        'investigated_at', to_char((now() - INTERVAL '30 minutes') AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')),
    NULL, now() - INTERVAL '30 minutes', now() - INTERVAL '5 minutes',
    2, now() + INTERVAL '1 minute', 'Phase 5 answered HTTP 503', NULL
),
(
    'seed-anom-001', 'PHASE_6', '["TXN-ANOM-SMALL-001"]', '{}', 'seed-anom-001', 'DELIVERED',
    now() - INTERVAL '70 minutes', 1,
    jsonb_build_object(
        'schema_version', 1, 'case_id', 'seed-anom-001', 'source_phase', 'PHASE_6',
        'transaction_ids', '["TXN-ANOM-SMALL-001"]'::jsonb, 'status', 'FAILED',
        'root_cause', NULL,
        'cited_evidence', '[]'::jsonb,
        'examined_evidence', '[{"kind": "transaction", "ref_id": "evt_anom_small_001"}]'::jsonb,
        'failure_reason', 'LLM_OUTPUT_INVALID', 'attempts', 2, 'model', 'gemini-3.8-flash',
        'investigated_at', to_char((now() - INTERVAL '1 hour') AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')),
    'LLM_OUTPUT_INVALID', now() - INTERVAL '1 hour', now() - INTERVAL '1 hour' + INTERVAL '1 second',
    1, NULL, NULL, now() - INTERVAL '1 hour' + INTERVAL '1 second'
),
(
    'seed-new-001', 'PHASE_3', '["TXN00012"]', '{}', 'seed-new-001', 'RECEIVED',
    now() - INTERVAL '2 minutes', 0,
    NULL, NULL, NULL, now() - INTERVAL '2 minutes',
    0, NULL, NULL, NULL
);
