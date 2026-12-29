-- Hand-made results for Phase 3 and Phase 6, in the shapes those phases write. They run after both phases' own
-- migrations have created the tables. Times are relative to now().

-- Phase 3: 17 stored results for 25 of the 197 events.
--   Latest per event: 14 MATCHED, 2 MATCHED_WITH_DIFFERENCE, 2 DUPLICATE, 7 UNMATCHED.
INSERT INTO reconciliation.match_results (gateway_event_id, bank_event_id, match_strategy, status, matched_at)
SELECT gateway, bank, strategy, status, now() - INTERVAL '3 hours' + n * INTERVAL '1 minute'
FROM (VALUES
    -- A failed attempt that stays stored after both events are matched to someone else below.
    (1,  'evt_gw_time_001',   'evt_bank_fuzzy_001',  'FUZZY',          'UNMATCHED'),
    (2,  'evt_gw_exact_001',  'evt_bank_exact_001',  'EXACT',          'MATCHED'),
    (3,  'evt_gw_time_001',   'evt_bank_time_001',   'TIME_WINDOW',    'MATCHED'),
    (4,  'evt_gw_fuzzy_001',  'evt_bank_fuzzy_001',  'FUZZY',          'MATCHED'),
    (5,  'evt_gw_split_001',  'evt_bank_split_001a', '1_TO_MANY',      'MATCHED'),
    (6,  'evt_gw_split_001',  'evt_bank_split_001b', '1_TO_MANY',      'MATCHED'),
    (7,  'evt_gw_comb_001',   'evt_bank_comb_001',   'MANY_TO_1',      'MATCHED'),
    (8,  'evt_gw_comb_002',   'evt_bank_comb_001',   'MANY_TO_1',      'MATCHED'),
    (9,  'evt_gw_comb_003',   'evt_bank_comb_001',   'MANY_TO_1',      'MATCHED'),
    (10, 'evt_gw_fee_001',    'evt_bank_fee_001',    'PARTIAL_AMOUNT', 'MATCHED_WITH_DIFFERENCE'),
    (11, 'evt_gw_dup_001',    'evt_bank_dup_001',    'EXACT',          'MATCHED'),
    -- The second gateway event is a duplicate of the first: Phase 3 stores one row for each of them.
    (12, 'evt_gw_dup_002',    NULL,                  'DUPLICATE',      'DUPLICATE'),
    (13, 'evt_gw_dup_001',    NULL,                  'DUPLICATE',      'DUPLICATE'),
    (14, 'evt_gw_curr_001',   'evt_bank_curr_001',   'CURRENCY',       'UNMATCHED'),
    (15, 'evt_gw_status_001', 'evt_bank_status_001', 'STATUS',         'UNMATCHED'),
    (16, 'evt_gw_miss_001',   'evt_bank_miss_001',   'MISSING_AMOUNT', 'UNMATCHED'),
    (17, 'evt_gw_orphan_001', NULL,                  'NO_MATCH',       'UNMATCHED')
) AS r(n, gateway, bank, strategy, status)
ORDER BY n;

-- Phase 6: 20 results for 19 events; evt_anom_small_001 was scored twice.
--   Same rule as Phase 6: flagged when anomaly_score >= 0.7 or at least one pattern counts (pattern_score > 0).
--   DESTINATION_* codes are context only and don't count.
INSERT INTO anomaly_detection.anomaly_results
    (event_id, anomaly_score, pattern_score, is_anomaly, detection_method, pattern_codes, model_version, created_at)
SELECT event_id, score, patterns, score >= 0.7 IS TRUE OR patterns > 0,
       'ISOLATION_FOREST+DBSCAN_AND_PATTERN_DETECTOR', codes::jsonb, '1.0',
       now() - INTERVAL '2 hours' + n * INTERVAL '1 minute'
FROM (VALUES
    (1,  'evt_anom_small_001', 0.31, 0, '[]'),
    (2,  'evt_gw_exact_001',   0.05, 0, '[]'),
    (3,  'evt_gw_comb_001',    0.10, 0, '[]'),
    (4,  'evt_gw_fuzzy_001',   0.12, 0, '[]'),
    (5,  'evt_gw_status_001',  0.18, 0, '[]'),
    (6,  'evt_gw_fee_001',     0.22, 0, '[]'),
    (7,  'evt_gw_split_001',   0.35, 0, '[]'),
    (8,  'evt_gw_miss_001',    NULL, 0, '[]'),
    (9,  'evt_gw_orphan_001',  0.70, 0, '[]'),
    (10, 'evt_anom_large_001', 0.74, 1, '["HIGH_TRANSACTION_AMOUNT"]'),
    (11, 'evt_anom_large_002', 0.81, 2, '["UNUSUAL_AMOUNT", "HIGH_TRANSACTION_AMOUNT"]'),
    (12, 'evt_anom_large_003', 0.90, 3, '["DBSCAN_NOISE", "UNUSUAL_AMOUNT", "HIGH_TRANSACTION_AMOUNT"]'),
    (13, 'evt_anom_large_004', 1.00, 3, '["DBSCAN_NOISE", "UNUSUAL_AMOUNT", "HIGH_TRANSACTION_AMOUNT"]'),
    (14, 'evt_anom_small_001', 0.58, 1, '["HIGH_TRANSACTION_VELOCITY"]'),
    (15, 'evt_anom_small_002', 0.60, 1, '["HIGH_TRANSACTION_VELOCITY"]'),
    (16, 'evt_anom_small_003', 0.62, 1, '["HIGH_TRANSACTION_VELOCITY"]'),
    (17, 'evt_anom_small_004', 0.66, 1, '["HIGH_TRANSACTION_VELOCITY", "DESTINATION_HIGH_VELOCITY"]'),
    (18, 'evt_anom_small_005', 0.71, 2, '["DBSCAN_NOISE", "HIGH_TRANSACTION_VELOCITY"]'),
    (19, 'evt_anom_small_006', 0.72, 0, '[]'),
    (20, 'evt_anom_small_007', 0.40, 0, '["DESTINATION_HIGH_VELOCITY"]')
) AS r(n, event_id, score, patterns, codes)
ORDER BY n;
