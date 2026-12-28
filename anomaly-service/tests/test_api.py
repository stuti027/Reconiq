import unittest

from fastapi.testclient import TestClient

from app.main import app


class AnomalyApiTest(unittest.TestCase):

    def test_health(self):
        with TestClient(app) as client:
            response = client.get("/health")

            self.assertEqual(response.status_code, 200)

            data = response.json()

            self.assertEqual(data["status"], "UP")
            self.assertEqual(data["model_load_status"], "loaded")
            self.assertEqual(data["isolation_forest"], "loaded")
            self.assertEqual(data["dbscan"], "loaded")
            self.assertEqual(data["dbscan_feature_count"], 10)
            self.assertEqual(data["threshold"], 0.7)

    def test_isolation_forest_score(self):
        payload = {
            "amount": 12.5,
            "velocity_10_steps": 1,
            "amount_zscore_10_steps": 0,
            "type": "PAYMENT",
        }

        with TestClient(app) as client:
            response = client.post("/score", json=payload)

            self.assertEqual(response.status_code, 200)

            data = response.json()

            self.assertGreaterEqual(data["anomaly_score"], 0)
            self.assertLessEqual(data["anomaly_score"], 1)
            self.assertIn("is_anomaly", data)
            self.assertIn("escalate", data)

    def test_dbscan_detects_noise_transaction(self):
        payload = {
            "amount": 5000,
            "velocity_10_steps": 3,
            "amount_zscore_10_steps": 2.5,
            "destination_velocity_10_steps": 2,
            "destination_transaction_count": 8,
            "type": "CASH_OUT",
        }

        with TestClient(app) as client:
            response = client.post("/score/dbscan", json=payload)

            self.assertEqual(response.status_code, 200)

            data = response.json()

            self.assertEqual(data["cluster"], -1)
            self.assertTrue(data["is_noise"])
            self.assertTrue(data["is_suspicious"])
            self.assertIn("DBSCAN_NOISE", data["patterns"])
            self.assertEqual(data["pattern_score"], 1.0)

    def test_dbscan_normal_transaction(self):
        payload = {
            "amount": 1000,
            "velocity_10_steps": 1,
            "amount_zscore_10_steps": 0,
            "destination_velocity_10_steps": 0,
            "destination_transaction_count": 0,
            "type": "PAYMENT",
        }

        with TestClient(app) as client:
            response = client.post("/score/dbscan", json=payload)

            self.assertEqual(response.status_code, 200)

            data = response.json()

            self.assertFalse(data["is_noise"])
            self.assertFalse(data["is_suspicious"])
            self.assertEqual(data["patterns"], [])
            self.assertEqual(data["pattern_score"], 0.0)

    def test_dbscan_rejects_invalid_input(self):
        payload = {
            "amount": -100,
            "velocity_10_steps": 1,
            "amount_zscore_10_steps": 0,
            "destination_velocity_10_steps": 0,
            "destination_transaction_count": 0,
            "type": "PAYMENT",
        }

        with TestClient(app) as client:
            response = client.post("/score/dbscan", json=payload)

            self.assertEqual(response.status_code, 422)

    def test_anomaly_request_accepts_pattern_score(self):
        from app.main import AnomalyCreateRequest

        payload = AnomalyCreateRequest(
            event_id="evt-test-1",
            pattern_score=3.0,
            is_anomaly=True,
            detection_method="DBSCAN_AND_PATTERN_DETECTOR",
        )

        self.assertIsNone(payload.anomaly_score)
        self.assertEqual(payload.pattern_score, 3.0)

    def test_anomaly_request_rejects_missing_scores(self):
        from pydantic import ValidationError
        from app.main import AnomalyCreateRequest

        with self.assertRaises(ValidationError):
            AnomalyCreateRequest(
                event_id="evt-test-2",
                is_anomaly=True,
                detection_method="DBSCAN_AND_PATTERN_DETECTOR",
            )


if __name__ == "__main__":
    unittest.main()
