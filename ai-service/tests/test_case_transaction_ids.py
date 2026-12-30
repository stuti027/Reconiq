"""A case's transaction_ids: transaction_ids from Phase 3, event_ids from Phase 6. Both must reach the real rows.

Uses the canonical rows from tests/fixtures. No Gemini calls.
"""

import unittest
import uuid

from app.agent.fakes import ScriptedReasoner
from app.agent.graph import run_investigation
from app.agent.prompt import build_prompt
from app.agent.evidence import label_evidence
from app.agent.reasoning import ReasoningOutput
from app.contracts import InvestigationRequest
from app.tools.transactions import find_transaction_id
from tests.test_similar_cases_tool import FakeEmbedder, unit_vector

FEE_EVENTS = ["evt_gw_fee_001", "evt_bank_fee_001"]
FEE_TRANSACTIONS = ["TXN-FEE-001", "BANK-FEE-001"]


class CaseTransactionIdsTest(unittest.TestCase):
    def investigate(self, source_phase: str, ids: list[str]):
        self.described: list[str] = []

        def find_similar(text, k=5, *, embedder=None, conn=None):
            self.described.append(text)
            return []

        self.request = InvestigationRequest(
            case_id="ids-" + uuid.uuid4().hex, source_phase=source_phase, transaction_ids=ids
        )
        unsure = ReasoningOutput(confident=False, root_cause=None, cited_evidence=[], missing=[])
        return run_investigation(
            self.request,
            reasoner=ScriptedReasoner([unsure]),
            embedder=FakeEmbedder(unit_vector(1.0)),
            find_similar_cases=find_similar,
        )

    def test_phase_6_event_ids_reach_the_transaction_rows(self) -> None:
        outcome = self.investigate("PHASE_6", FEE_EVENTS)

        self.assertEqual({e.ref.kind for e in outcome.evidence}, {"transaction"})
        self.assertEqual({e.ref.ref_id for e in outcome.evidence}, set(FEE_EVENTS))

    def test_both_kinds_of_id_give_the_same_evidence(self) -> None:
        by_event = self.investigate("PHASE_6", FEE_EVENTS)
        described_by_event = self.described
        by_transaction = self.investigate("PHASE_3", FEE_TRANSACTIONS)

        self.assertEqual([e.ref for e in by_event.evidence], [e.ref for e in by_transaction.evidence])
        self.assertEqual(described_by_event, self.described)

    def test_the_model_is_shown_the_real_amounts(self) -> None:
        outcome = self.investigate("PHASE_6", FEE_EVENTS)
        prompt = build_prompt(self.request, label_evidence(outcome.evidence)[0])

        for row in (e.item.data for e in label_evidence(outcome.evidence)[0]):
            self.assertIn(str(row["amount_value"]), prompt)
        self.assertIn("get_transaction_group(transaction_id=TXN-FEE-001)", prompt)

    def test_a_transaction_named_twice_is_read_once(self) -> None:
        outcome = self.investigate("PHASE_6", ["evt_gw_fee_001", "TXN-FEE-001"])

        self.assertEqual([e.ref.ref_id for e in outcome.evidence], ["evt_gw_fee_001"])

    def test_an_unknown_id_finds_nothing(self) -> None:
        self.assertEqual(self.investigate("PHASE_6", ["evt-" + uuid.uuid4().hex]).evidence, [])

    def test_find_transaction_id(self) -> None:
        self.assertEqual(find_transaction_id("evt_gw_fee_001"), "TXN-FEE-001")
        self.assertIsNone(find_transaction_id("TXN-FEE-001"))
        self.assertIsNone(find_transaction_id("a\x00b"))


if __name__ == "__main__":
    unittest.main()
