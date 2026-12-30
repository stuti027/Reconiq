import unittest
import uuid

import psycopg
from fastapi.testclient import TestClient

from app.main import app, connect
from app.tools.similar_cases import EMBEDDING_DIMENSIONS, ensure_past_cases_table


def case_id() -> str:
    return "subphase42-" + uuid.uuid4().hex


class InvestigateContractTest(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)
        self.created: list[str] = []

    def tearDown(self) -> None:
        if not self.created:
            return
        try:
            with connect() as conn:
                conn.execute(
                    """
                    DELETE FROM investigation.cases
                    WHERE case_id = ANY(%s)
                    """,
                    (self.created,),
                )
                if conn.execute("SELECT to_regclass('investigation.past_cases')").fetchone()[0] is not None:
                    conn.execute("DELETE FROM investigation.past_cases WHERE case_id = ANY(%s)", (self.created,))
        except psycopg.errors.UndefinedTable:
            return

    def post(self, body: dict):
        response = self.client.post("/investigate", json=body)
        if response.status_code == 202 and isinstance(body.get("case_id"), str):
            self.created.append(body["case_id"])
        return response

    def test_phase3_request_is_accepted(self) -> None:
        response = self.post(
            {
                "case_id": case_id(),
                "source_phase": "PHASE_3",
                "transaction_ids": ["TXN-ONE"],
                "context": {"note": "single"},
            }
        )
        self.assertEqual(response.status_code, 202)
        self.assertEqual(response.json()["status"], "accepted")

    def test_phase6_request_with_many_ids_is_accepted(self) -> None:
        cid = case_id()
        response = self.post(
            {
                "case_id": cid,
                "source_phase": "PHASE_6",
                "transaction_ids": ["TXN-A", "TXN-B", "TXN-C"],
                "context": {},
            }
        )
        self.assertEqual(response.status_code, 202)
        body = response.json()
        self.assertEqual(body["case_id"], cid)
        self.assertEqual(body["status"], "accepted")

    def test_malformed_request_is_422(self) -> None:
        response = self.client.post(
            "/investigate",
            content="not-json",
            headers={"Content-Type": "application/json"},
        )
        self.assertEqual(response.status_code, 422)

    def test_invalid_source_phase_is_422(self) -> None:
        response = self.post(
            {
                "case_id": case_id(),
                "source_phase": "PHASE_9",
                "transaction_ids": ["TXN-ONE"],
            }
        )
        self.assertEqual(response.status_code, 422)

    def test_empty_transaction_ids_is_422(self) -> None:
        response = self.post(
            {
                "case_id": case_id(),
                "source_phase": "PHASE_3",
                "transaction_ids": [],
            }
        )
        self.assertEqual(response.status_code, 422)

    def test_unknown_transaction_id_is_accepted(self) -> None:
        response = self.post(
            {
                "case_id": case_id(),
                "source_phase": "PHASE_3",
                "transaction_ids": ["TXN-DOES-NOT-EXIST"],
                "context": {},
            }
        )
        self.assertEqual(response.status_code, 202)
        self.assertEqual(response.json()["status"], "accepted")

    def test_same_case_and_same_content_is_already_received(self) -> None:
        body = {
            "case_id": case_id(),
            "source_phase": "PHASE_3",
            "transaction_ids": ["TXN-ONE"],
            "context": {"fee": 50},
        }
        first = self.post(body)
        second = self.post(body)
        self.assertEqual(first.status_code, 202)
        self.assertEqual(first.json()["status"], "accepted")
        self.assertEqual(second.status_code, 202)
        self.assertEqual(second.json()["status"], "already_received")
        with connect() as conn:
            count = conn.execute(
                """
                SELECT count(*)
                FROM investigation.cases
                WHERE case_id = %s
                """,
                (body["case_id"],),
            ).fetchone()[0]
        self.assertEqual(count, 1)

    def test_same_case_and_different_content_is_conflict(self) -> None:
        cid = case_id()
        first = self.post(
            {
                "case_id": cid,
                "source_phase": "PHASE_3",
                "transaction_ids": ["TXN-ONE"],
            }
        )
        second = self.post(
            {
                "case_id": cid,
                "source_phase": "PHASE_3",
                "transaction_ids": ["TXN-OTHER"],
            }
        )
        self.assertEqual(first.status_code, 202)
        self.assertEqual(second.status_code, 409)
        self.assertEqual(second.json()["detail"], "CASE_ID_CONFLICT")

    def test_request_is_persisted_before_accepted_response(self) -> None:
        cid = case_id()
        response = self.post(
            {
                "case_id": cid,
                "source_phase": "PHASE_6",
                "transaction_ids": ["TXN-A", "TXN-B"],
                "context": {"cluster": "c1"},
            }
        )
        self.assertEqual(response.status_code, 202)
        with connect() as conn:
            row = conn.execute(
                """
                SELECT source_phase, transaction_ids, context, status
                FROM investigation.cases
                WHERE case_id = %s
                """,
                (cid,),
            ).fetchone()
        self.assertIsNotNone(row)
        self.assertEqual(row[0], "PHASE_6")
        self.assertEqual(row[1], ["TXN-A", "TXN-B"])
        self.assertEqual(row[2], {"cluster": "c1"})
        self.assertEqual(row[3], "RECEIVED")

    def test_reopened_case_is_investigated_again(self) -> None:
        body = self.finished_case()

        reopened = self.post({**body, "reopen_count": 1})

        self.assertEqual((reopened.status_code, reopened.json()["status"]), (202, "accepted"))
        self.assertEqual(
            self.stored(body["case_id"]),
            ("RECEIVED", 0, None, None, None, None, 1, {"fee": 50}),
        )
        with connect() as conn:
            remembered = conn.execute(
                "SELECT count(*) FROM investigation.past_cases WHERE case_id = %s", (body["case_id"],)
            ).fetchone()[0]
        self.assertEqual(remembered, 0, "a rejected answer must not be used as a past case")

    def test_reopened_case_can_have_new_content(self) -> None:
        body = self.finished_case()

        reopened = self.post({**body, "context": {"fee": 75}, "reopen_count": 1})

        self.assertEqual(reopened.json()["status"], "accepted")
        self.assertEqual(self.stored(body["case_id"])[-1], {"fee": 75})

    def test_resends_do_not_restart_a_reopened_case(self) -> None:
        body = self.finished_case()
        self.post({**body, "reopen_count": 1})
        with connect() as conn:
            conn.execute(
                "UPDATE investigation.cases SET status = 'IN_PROGRESS' WHERE case_id = %s", (body["case_id"],)
            )

        same = self.post({**body, "reopen_count": 1})
        from_before = self.post({**body, "context": {"fee": 1}})
        other_content = self.post({**body, "context": {"fee": 1}, "reopen_count": 1})

        self.assertEqual(same.json()["status"], "already_received")
        self.assertEqual(from_before.json()["status"], "already_received")
        self.assertEqual(other_content.status_code, 409)
        self.assertEqual(self.stored(body["case_id"])[0], "IN_PROGRESS")

    def test_reopened_case_never_seen_before_is_accepted(self) -> None:
        body = {"case_id": case_id(), "source_phase": "PHASE_3", "transaction_ids": ["TXN-ONE"], "reopen_count": 2}

        self.assertEqual(self.post(body).json()["status"], "accepted")
        self.assertEqual(self.stored(body["case_id"])[6], 2)

    def finished_case(self) -> dict:
        """A delivered case whose answer is also remembered as a past case."""
        body = {
            "case_id": case_id(),
            "source_phase": "PHASE_3",
            "transaction_ids": ["TXN-ONE"],
            "context": {"fee": 50},
        }
        self.post(body)
        ensure_past_cases_table()
        with connect() as conn:
            conn.execute(
                """
                UPDATE investigation.cases
                SET status = 'DELIVERED', pickup_count = 1, result = '{}', failure_reason = 'x',
                    finished_at = now(), delivered_at = now()
                WHERE case_id = %s
                """,
                (body["case_id"],),
            )
            conn.execute(
                """
                INSERT INTO investigation.past_cases
                    (case_id, transaction_ids, description_text, root_cause, embedding, embedding_model)
                VALUES (%s, '["TXN-ONE"]', 'd', 'r', array_fill(0.1, ARRAY[%s])::vector, 'contract-test')
                """,
                (body["case_id"], EMBEDDING_DIMENSIONS),
            )
        return body

    def stored(self, cid: str) -> tuple:
        with connect() as conn:
            return conn.execute(
                """
                SELECT status, pickup_count, result, failure_reason, finished_at, delivered_at, reopen_count, context
                FROM investigation.cases WHERE case_id = %s
                """,
                (cid,),
            ).fetchone()


if __name__ == "__main__":
    unittest.main()
