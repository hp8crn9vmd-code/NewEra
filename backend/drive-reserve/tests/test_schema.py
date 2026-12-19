import sqlite3
import unittest
from pathlib import Path

SCHEMA = Path(__file__).resolve().parents[1] / "schema.sql"

class LedgerTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript(SCHEMA.read_text())
        self.db.execute("INSERT INTO reserve_accounts(account_id) VALUES ('account')")
        for i in range(7):
            self.db.execute("INSERT INTO recharge_requests VALUES (?, 'account', 100, 200)", (str(i),))

    def tearDown(self):
        self.db.close()

    def grant(self, tx, request, now=100):
        self.db.execute("INSERT INTO verified_rewards VALUES (?, ?, ?, 43200)", (tx, request, now))

    def balance(self):
        return self.db.execute("SELECT expires_at FROM reserve_accounts").fetchone()[0]

    def test_capacity(self):
        for i in range(5):
            self.grant(str(i), str(i))
        self.assertEqual(self.balance(), 216100)
        with self.assertRaises(sqlite3.IntegrityError):
            self.grant("5", "5")
        self.assertEqual(self.balance(), 216100)

    def test_duplicate_transaction(self):
        self.grant("tx", "0")
        with self.assertRaises(sqlite3.IntegrityError):
            self.grant("tx", "1")
        self.assertEqual(self.balance(), 43300)

    def test_duplicate_request(self):
        self.grant("tx", "0")
        with self.assertRaises(sqlite3.IntegrityError):
            self.grant("other", "0")
        self.assertEqual(self.balance(), 43300)

    def test_expired_request(self):
        with self.assertRaises(sqlite3.IntegrityError):
            self.grant("tx", "0", 201)
        self.assertEqual(self.balance(), 0)

    def test_unknown_request(self):
        with self.assertRaises(sqlite3.IntegrityError):
            self.grant("tx", "unknown")
        self.assertEqual(self.balance(), 0)

    def test_wrong_amount(self):
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO verified_rewards VALUES ('tx', '0', 100, 1)")
        self.assertEqual(self.balance(), 0)

if __name__ == "__main__":
    unittest.main()
