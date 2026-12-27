import unittest

from fastapi.testclient import TestClient
from sqlalchemy import text

from app.database import SessionLocal
from app.main import app


class MockScorer:
    threshold = 0.7

    def score(self, **kwargs):
        if kwargs["amount"] > 1000000:
            return 0.95
        return 0.2


class AnomalyStorageApiTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.db = SessionLocal()

        cls.event_id = cls.db.execute(
            text("""
                SELECT event_id
                FROM normalization.canonical_transactions
                LIMIT 1
            """)
        ).scalar_one()

        cls.db.close()

    def setUp(self):
        app.state.scorer = MockScorer()
        self.client = TestClient(app)

    def tearDown(self):
        self.client.close()

    def test_health_and_score(self):
        health = self.client.get("/health")
        self.assertEqual(health.status_code, 200)
        self.assertEqual(health.json()["threshold"], 0.7)

        score = self.client.post(
            "/score",
            json={
                "amount": 12.5,
                "velocity_10_steps": 1,
                "amount_zscore_10_steps": 0,
                "type": "PAYMENT",
            },
        )

        self.assertEqual(score.status_code, 200)
        self.assertEqual(score.json()["anomaly_score"], 0.2)
        self.assertFalse(score.json()["is_anomaly"])

    def test_anomaly_storage_and_retrieval(self):
        payload = {
            "event_id": self.event_id,
            "anomaly_score": 0.95,
            "is_anomaly": True,
            "detection_method": "TEST",
            "pattern_codes": ["HIGH_TRANSACTION_AMOUNT"],
            "model_version": "test-v1",
        }

        saved = self.client.post("/anomalies", json=payload)

        self.assertEqual(saved.status_code, 201)
        anomaly_id = saved.json()["anomaly_id"]

        retrieved = self.client.get(
            f"/anomalies/{self.event_id}"
        )

        self.assertEqual(retrieved.status_code, 200)

        matching = [
            item for item in retrieved.json()
            if item["anomaly_id"] == anomaly_id
        ]

        self.assertEqual(len(matching), 1)
        self.assertEqual(
            matching[0]["pattern_codes"],
            ["HIGH_TRANSACTION_AMOUNT"],
        )

        recent = self.client.get("/anomalies?limit=10")
        self.assertEqual(recent.status_code, 200)

        self.assertTrue(
            any(item["anomaly_id"] == anomaly_id for item in recent.json())
        )

        with SessionLocal() as db:
            db.execute(
                text("""
                    DELETE FROM anomaly_detection.anomaly_results
                    WHERE anomaly_id = :anomaly_id
                """),
                {"anomaly_id": anomaly_id},
            )
            db.commit()

    def test_recent_results_endpoint(self):
        response = self.client.get("/anomalies/recent?limit=10")

        self.assertEqual(response.status_code, 200)

        results = response.json()

        self.assertIsInstance(results, list)
        self.assertLessEqual(len(results), 10)

        for result in results:
            self.assertIn("event_id", result)
            self.assertIn("anomaly_score", result)
            self.assertIn("is_anomaly", result)
            self.assertIn("detection_method", result)

if __name__ == "__main__":
    unittest.main()
