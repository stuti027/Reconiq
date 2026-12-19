import unittest

from fastapi.testclient import TestClient

from app.main import app


class AnomalyApiTest(unittest.TestCase):
    def test_health_and_score_thresholds(self):
        with TestClient(app) as client:
            health = client.get("/health")
            self.assertEqual(health.status_code, 200)
            self.assertEqual(
                health.json(),
                {
                    "status": "UP",
                    "model_load_status": "loaded",
                    "threshold": 0.7,
                },
            )

            normal = client.post(
                "/score",
                json={
                    "amount": 12.5,
                    "velocity_10_steps": 1,
                    "amount_zscore_10_steps": 0,
                    "type": "PAYMENT",
                },
            )
            extreme = client.post(
                "/score",
                json={
                    "amount": 100000000,
                    "velocity_10_steps": 10,
                    "amount_zscore_10_steps": 20,
                    "type": "TRANSFER",
                },
            )

            self.assertEqual(normal.status_code, 200)
            self.assertLess(normal.json()["anomaly_score"], 0.7)
            self.assertFalse(normal.json()["escalate"])
            self.assertEqual(extreme.status_code, 200)
            self.assertGreater(extreme.json()["anomaly_score"], normal.json()["anomaly_score"])
            self.assertLessEqual(extreme.json()["anomaly_score"], 1)
            self.assertTrue(extreme.json()["escalate"])
