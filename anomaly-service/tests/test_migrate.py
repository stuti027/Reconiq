import unittest

from sqlalchemy import text

from app.database import engine
from app.migrate import migrate

DROP = "DROP SCHEMA IF EXISTS anomaly_detection CASCADE"


class MigrateTest(unittest.TestCase):
    """Every test rolls back, so the database keeps its tables and results."""

    def setUp(self):
        self.connection = engine.connect()
        self.transaction = self.connection.begin()

    def tearDown(self):
        self.transaction.rollback()
        self.connection.close()

    def test_creates_everything_once_on_a_fresh_database(self):
        self.connection.execute(text(DROP))

        self.assertEqual(
            migrate(self.connection), ["V1__create_anomaly_results.sql", "V2__add_pattern_score.sql"]
        )
        self.assertEqual(migrate(self.connection), [])

    def test_adds_only_what_a_database_migrated_by_hand_is_missing(self):
        self.connection.execute(text(DROP))
        migrate(self.connection)
        self.connection.execute(
            text("ALTER TABLE anomaly_detection.anomaly_results DROP COLUMN pattern_score")
        )

        self.assertEqual(migrate(self.connection), ["V2__add_pattern_score.sql"])

    def test_fails_when_phase_2_has_not_created_its_table(self):
        self.connection.execute(text("ALTER SCHEMA normalization RENAME TO normalization_hidden"))

        with self.assertRaisesRegex(RuntimeError, "normalization-service"):
            migrate(self.connection)


if __name__ == "__main__":
    unittest.main()
