# Phase 3: Reconciliation Service Testing

## 1. Overview

This document records the integration and functional testing performed on **Phase 3: Reconciliation Service** of the Reconiq project.

The objective was to verify that the reconciliation engine correctly identifies matching transactions, handles settlement variations, detects duplicates, and prevents incorrect matches when transaction attributes are incompatible.

Testing covered the complete transaction flow from ingestion and normalization to reconciliation and database persistence.

**Testing date:** 29 December 2026

**Test environment:**
- Java 21
- Spring Boot
- Apache Kafka
- PostgreSQL
- Redis
- Docker

## 2. Transaction Processing Flow

The tests followed the following pipeline:

1. Transactions were submitted through the Phase 1 ingestion API.
2. Raw transaction events were published to Kafka.
3. Phase 2 normalized the transactions and stored canonical records in PostgreSQL.
4. Phase 3 consumed canonical transactions and performed reconciliation.
5. Matching results were persisted in the reconciliation database.
6. Unmatched transactions were retained for pending reconciliation and subsequently checked for case creation through Phase 5.

### API Endpoints

| Component | Endpoint |
|---|---|
| Phase 1 Ingestion | `POST http://localhost:8080/api/v1/ingest/event` |
| Phase 2 Health | `GET http://localhost:8090/health` |
| Phase 5 Cases | `GET http://localhost:8085/api/v1/cases` |

## 3. Test Cases and Results

### Test Case 1: Exact One-to-One Matching

**Objective:** Verify that a gateway transaction and bank transaction with identical transaction details are successfully matched.

**Test data:**

| Parameter | Gateway | Bank |
|---|---|---|
| Event ID | `e2e3-exact-gw-001` | `e2e3-exact-bank-001` |
| Transaction ID | `e2e3-exact-001` | `e2e3-exact-001` |
| Reference ID | `REF-E2E3-EXACT` | `REF-E2E3-EXACT` |
| Amount | ₹1,250 | ₹1,250 |
| Currency | INR | INR |
| Status | SUCCESS | SETTLED |
| Settlement ID | `SET-E2E3-EXACT` | `SET-E2E3-EXACT` |

**Database result:**

| Match ID | Strategy | Status |
|---|---|---|
| 15 | EXACT | MATCHED |

**Result: PASSED**

The reconciliation engine successfully identified and persisted an exact one-to-one match.

---

### Test Case 2: One-to-Many Matching (Split Settlement)

**Objective:** Verify that one gateway transaction can be reconciled against multiple bank transactions when their combined amount equals the gateway transaction amount.

**Test data:**

| Transaction | Source | Amount |
|---|---|---:|
| `e2e3-split-gw-001` | Payment Gateway | ₹4,000 |
| `e2e3-split-bank-001` | Bank | ₹2,000 |
| `e2e3-split-bank-002` | Bank | ₹2,000 |

Shared settlement ID: `SET-E2E3-SPLIT`

**Database result:**

| Match ID | Strategy | Status |
|---|---|---|
| 16 | 1_TO_MANY | MATCHED |
| 17 | 1_TO_MANY | MATCHED |

**Result: PASSED**

The ₹4,000 gateway transaction was successfully reconciled against two ₹2,000 bank transactions.

Both bank components received successful match records.

---

### Test Case 3: Fee-Adjusted Matching

**Objective:** Verify that minor amount differences within the configured tolerance are accepted.

**Configured tolerance:** ₹50

**Test data:**

| Parameter | Gateway | Bank |
|---|---|---|
| Event ID | `e2e3-fee-gw-001` | `e2e3-fee-bank-001` |
| Amount | ₹4,000 | ₹3,970 |
| Difference | ₹30 | |
| Currency | INR | INR |
| Reference ID | `REF-E2E3-FEE` | `REF-E2E3-FEE` |
| Settlement ID | `SET-E2E3-FEE` | `SET-E2E3-FEE` |

**Database result:**

| Match ID | Strategy | Status |
|---|---|---|
| 18 | PARTIAL_AMOUNT | MATCHED_WITH_DIFFERENCE |

**Result: PASSED**

The ₹30 difference was accepted because it was within the configured ₹50 tolerance.

The result was persisted using the `MATCHED_WITH_DIFFERENCE` status.

---

### Test Case 4: Unmatched Transaction Handling

**Objective:** Verify that a transaction without a corresponding bank transaction is retained for pending reconciliation and eventually finalized.

**Test data:**

| Parameter | Value |
|---|---|
| Event ID | `e2e3-unmatched-gw-001` |
| Transaction ID | `e2e3-unmatched-txn-001` |
| Amount | ₹1,500 |
| Currency | INR |
| Source | PAYMENT_GATEWAY |
| Settlement ID | `SET-E2E3-UNMATCHED` |

**Verification:**

The transaction was initially recorded in `reconciliation.pending_reconciliations`.

After the configured waiting period, the database showed:

- `case_created = true`
- `finalized_at` populated

The Phase 5 case API also returned the corresponding case.

**Case ID:** `CASE-P3-9da6dc0d0e068d3b5bded5c5`

**Case state:** `OPEN`

**Result: PASSED**

The unmatched transaction was retained, finalized after the waiting period, and successfully resulted in a resolution case.

---

### Test Case 5: Duplicate Event Detection

**Objective:** Verify that submitting the same event again does not create duplicate ingestion records.

**Test event ID:** `e2e3-unmatched-gw-001`

**API response:**

```text
HTTP Status: 409
Duplicate event ignored: e2e3-unmatched-gw-001
```

**Database verification:**

```text
event_id                | record_count
e2e3-unmatched-gw-001   | 1
```

**Result: PASSED**

The duplicate event was rejected with HTTP 409, and only one raw transaction record was persisted.

---

### Test Case 6: Many-to-One Matching

**Objective:** Verify that multiple gateway transactions can be reconciled against one bank transaction when their combined amount equals the bank amount.

**Test data:**

| Transaction | Source | Amount |
|---|---|---:|
| `e2e3-m2o-v2-gw-001` | Payment Gateway | ₹2,000 |
| `e2e3-m2o-v2-gw-002` | Payment Gateway | ₹2,000 |
| `e2e3-m2o-v2-bank-001` | Bank | ₹4,000 |

Shared settlement ID: `SET-E2E3-M2O-V2`

Unique reference IDs were used for each transaction.

**Database result:**

| Match ID | Strategy | Status |
|---|---|---|
| 22 | MANY_TO_1 | MATCHED |
| 23 | MANY_TO_1 | MATCHED |

**Result: PASSED**

Both gateway transactions were successfully matched against the same bank transaction.

The combined gateway amount of ₹4,000 equalled the bank amount of ₹4,000.

---

### Test Case 7: Many-to-Many Settlement Matching

**Objective:** Verify the reconciliation behaviour when multiple gateway and bank transactions share a settlement ID.

**Test data:**

| Transaction | Source | Amount |
|---|---|---:|
| `e2e3-m2m-gw-001` | Payment Gateway | ₹2,000 |
| `e2e3-m2m-gw-002` | Payment Gateway | ₹2,000 |
| `e2e3-m2m-bank-001` | Bank | ₹2,000 |
| `e2e3-m2m-bank-002` | Bank | ₹2,000 |

Shared settlement ID: `SET-E2E3-M2M`

**Total gateway amount:** ₹4,000

**Total bank amount:** ₹4,000

**Database result:**

| Match ID | Gateway | Bank | Strategy | Status |
|---|---|---|---|---|
| 25 | `e2e3-m2m-gw-001` | `e2e3-m2m-bank-001` | SETTLEMENT | MATCHED |
| 26 | `e2e3-m2m-gw-002` | `e2e3-m2m-bank-002` | SETTLEMENT | MATCHED |

**Result: PASSED**

The reconciliation engine produced two individual settlement matches, pairing the gateway and bank transactions by their corresponding amounts.

Both matches were successfully persisted.

Note: This test verified the observed two-pair settlement behaviour. It did not independently establish how the system handles every possible ambiguous many-to-many arrangement.

---

### Test Case 8: Transaction Status Mismatch

**Objective:** Verify that transactions with incompatible canonical statuses are not incorrectly reconciled.

**Test data:**

| Parameter | Gateway | Bank |
|---|---|---|
| Event ID | `e2e3-status-gw-001` | `e2e3-status-bank-001` |
| Amount | ₹1,500 | ₹1,500 |
| Currency | INR | INR |
| Original Status | SUCCESS | FAILED |
| Canonical Status | COMPLETED | FAILED |
| Settlement ID | `SET-E2E3-STATUS` | `SET-E2E3-STATUS` |

**Database verification:**

No match records were returned for the two event IDs.

Both transactions were subsequently found in `reconciliation.pending_reconciliations`.

| Event ID | Case Created | Finalized |
|---|---|---|
| `e2e3-status-gw-001` | false | NULL |
| `e2e3-status-bank-001` | false | NULL |

**Result: PASSED**

The engine did not produce a successful match between transactions with incompatible canonical statuses. Both were retained for pending reconciliation.

---

### Test Case 9: Currency Mismatch

**Objective:** Verify that transactions with different currencies are not matched, even when their numerical amounts and reference IDs are identical.

**Test data:**

| Parameter | Gateway | Bank |
|---|---|---|
| Event ID | `e2e3-currency-gw-001` | `e2e3-currency-bank-001` |
| Amount | 1,500 | 1,500 |
| Currency | INR | USD |
| Canonical Status | COMPLETED | COMPLETED |
| Reference ID | `REF-E2E3-CURRENCY` | `REF-E2E3-CURRENCY` |
| Settlement ID | `SET-E2E3-CURRENCY` | `SET-E2E3-CURRENCY` |

**Database verification:**

No matching records were returned for either event ID.

**Result: PASSED**

The reconciliation engine did not match transactions with different currencies.

## 4. Consolidated Test Results

| Sl. No. | Test Scenario | Result |
|---:|---|---|
| 1 | Exact One-to-One Matching | PASSED |
| 2 | One-to-Many Matching | PASSED |
| 3 | Fee-Adjusted Matching | PASSED |
| 4 | Unmatched Transaction Handling | PASSED |
| 5 | Duplicate Event Detection | PASSED |
| 6 | Many-to-One Matching | PASSED |
| 7 | Many-to-Many Settlement Matching | PASSED |
| 8 | Transaction Status Mismatch | PASSED |
| 9 | Currency Mismatch | PASSED |

**Total test scenarios: 9**

**Passed: 9**

**Failed: 0**

## 5. Database Verification

The following database tables were used to verify the test results:

| Database Table | Purpose |
|---|---|
| `normalization.canonical_transactions` | Verify normalized transaction details |
| `reconciliation.match_results` | Verify reconciliation outcomes |
| `reconciliation.pending_reconciliations` | Verify pending and finalized unmatched transactions |

### Example Verification Queries

**Check canonical transactions:**

```sql
SELECT *
FROM normalization.canonical_transactions
ORDER BY event_timestamp DESC;
```

**Check reconciliation results:**

```sql
SELECT *
FROM reconciliation.match_results
ORDER BY matched_at DESC;
```

**Check pending reconciliation records:**

```sql
SELECT *
FROM reconciliation.pending_reconciliations
ORDER BY first_seen_at DESC;
```

## 6. Conclusion

Phase 3 reconciliation testing successfully covered nine functional scenarios.

The tests demonstrated that the reconciliation service can:

- Identify exact transaction matches.
- Handle split settlements.
- Handle multiple gateway transactions against one bank transaction.
- Accept amount differences within the configured tolerance.
- Process settlement groups containing multiple transactions from both sources.
- Detect and reject duplicate events.
- Retain unmatched transactions for further processing.
- Avoid successful matches when canonical transaction statuses differ.
- Avoid successful matches when transaction currencies differ.

Database verification confirmed the persistence of successful matches, duplicate rejection, and unmatched transaction lifecycle updates.

**Overall conclusion: All nine executed Phase 3 test scenarios passed their expected checks.**

