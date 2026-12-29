"""Check Room's generated create SQL with SQLite after compiling DevDebug."""
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
GENERATED = ROOT / "app/build/generated/ksp/devDebug/kotlin/com/kineticafeel/shortdrama/data"


class FirstInstallSchemaTest(unittest.TestCase):
    def open_schema(self, path):
        self.assertTrue(path.is_file(), "Compile DevDebug to generate the Room schema")
        source = path.read_text()
        statements = re.findall(r'connection\.execSQL\("(CREATE (?:TABLE|(?:UNIQUE )?INDEX)[^"]+)"\)', source)
        self.assertTrue(statements)
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        database = Path(directory.name) / "first_install.db"
        with sqlite3.connect(database) as db:
            for sql in statements:
                db.execute(sql)
        db.close()
        return database

    def test_playback_fresh_install_builds_all_current_tables(self):
        database = self.open_schema(GENERATED / "db/AppDatabase_Impl.kt")
        with sqlite3.connect(database) as db:
            self.assertEqual(
                {"drama_state", "episode_progress", "search_history", "engagement_state",
                 "pending_favorite_removal", "recommendation_history"},
                {row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name <> 'room_master_table'")},
            )
            db.execute("INSERT INTO episode_progress VALUES ('first_drama', 1, 875, 1000, 10)")
        db.close()
        with sqlite3.connect(database) as reader:
            self.assertEqual(875, reader.execute("SELECT positionMs FROM episode_progress").fetchone()[0])
        reader.close()

    def test_economy_schema_preserves_distinct_assets_and_micros(self):
        database = self.open_schema(GENERATED / "economy/EconomyDatabase_Impl.kt")
        with sqlite3.connect(database) as db:
            db.execute("INSERT INTO balance (id, amountMicros) VALUES (0, 19)")
            db.execute("INSERT INTO coin_balance (id, coins) VALUES (0, 123)")
        db.close()
        with sqlite3.connect(database) as reader:
            self.assertEqual(19, reader.execute("SELECT amountMicros FROM balance").fetchone()[0])
            self.assertEqual(123, reader.execute("SELECT coins FROM coin_balance").fetchone()[0])
            for table in ("reward_entry", "exchange_spin_opportunity", "okspin_payout", "cash_pool_daily_task", "playback_report"):
                self.assertTrue(reader.execute(f"PRAGMA table_info({table})").fetchall(), table)
        reader.close()

    def migrate_watch_time(self, db, kotlin_file, versions=None):
        source = ROOT / "app/src/main/java/com/kineticafeel/shortdrama/data" / kotlin_file
        text = source.read_text()
        if versions:
            start, end = versions
            text = text.split(f"Migration({start}, {end}) {{", 1)[1].split("\n        }", 1)[0]
        statements = re.findall(r'db\.execSQL\("([^"]+)"\)', text)
        self.assertTrue(statements)
        for sql in statements:
            db.execute(sql)

    def test_playback_upgrade_freezes_the_historical_high_water(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("CREATE TABLE drama_state (dramaId TEXT PRIMARY KEY, maxUnlockedIndex INTEGER, watched INTEGER)")
            db.execute("INSERT INTO drama_state VALUES ('watching', 12, 1), ('favorite', 1, 0)")
            self.migrate_watch_time(db, "db/AppDatabase.kt")
            db.execute("UPDATE drama_state SET maxUnlockedIndex = 15 WHERE dramaId = 'watching'")
            self.assertEqual(
                [("favorite", 1, 0), ("watching", 15, 12)],
                db.execute("SELECT dramaId, maxUnlockedIndex, legacyWatchMaxEpisode FROM drama_state ORDER BY dramaId").fetchall(),
            )

    def test_economy_upgrade_preserves_qualified_episodes_and_existing_balances(self):
        fresh_database = self.open_schema(GENERATED / "economy/EconomyDatabase_Impl.kt")
        with sqlite3.connect(":memory:") as db, sqlite3.connect(fresh_database) as fresh:
            db.execute("CREATE TABLE cash_pool_episode (periodId TEXT NOT NULL, dramaId TEXT NOT NULL, episodeIndex INTEGER NOT NULL, coverage TEXT NOT NULL, qualified INTEGER NOT NULL, PRIMARY KEY(periodId, dramaId, episodeIndex))")
            db.execute("CREATE TABLE coin_balance (id INTEGER PRIMARY KEY, coins INTEGER NOT NULL)")
            db.execute("CREATE TABLE task_counter (taskId TEXT PRIMARY KEY, count INTEGER, claimedTier INTEGER)")
            db.execute("CREATE TABLE withdraw_state (id INTEGER PRIMARY KEY, watchBaselineCount INTEGER)")
            db.execute("INSERT INTO cash_pool_episode VALUES ('p', 'drama', 1, '', 1), ('p', 'drama', 2, '0:20000', 0)")
            db.execute("INSERT INTO coin_balance VALUES (0, 4567)")
            db.execute("INSERT INTO task_counter VALUES ('total_drama', 30, 2)")
            db.execute("INSERT INTO withdraw_state VALUES (0, 10)")
            self.migrate_watch_time(db, "economy/EconomyDatabase.kt", (1, 2))
            db.execute("INSERT INTO episode_watch VALUES ('drama', 1, 30001), ('drama', 2, 25000)")
            self.migrate_watch_time(db, "economy/EconomyDatabase.kt", (3, 4))
            db.execute("""INSERT INTO playback_report VALUES
                ('pending', 'video_play_complete', 'drama', 1, 20000, 20000, 20000, 1, 1, 100, 'us', 'en', 1, 1, 0, 0, 0),
                ('sent', 'video_play_complete', 'drama', 2, 20000, 20000, 20000, 1, 1, 200, 'us', 'en', 0, 1, 1, 300, 0)""")
            self.migrate_watch_time(db, "economy/EconomyDatabase.kt", (4, 5))
            for table in ("cash_pool_episode", "episode_watch", "playback_report"):
                self.assertEqual(fresh.execute(f"PRAGMA table_info({table})").fetchall(),
                                 db.execute(f"PRAGMA table_info({table})").fetchall())
            self.assertEqual([(1, 1, 0), (2, 0, 0)],
                             db.execute("SELECT episodeIndex, qualified, elapsedMillis FROM cash_pool_episode ORDER BY episodeIndex").fetchall())
            self.assertEqual([(1, 0, 1, 0), (2, 25000, 0, 0)], db.execute(
                "SELECT episodeIndex, elapsedMillis, counted, contentComplete FROM episode_watch ORDER BY episodeIndex"
            ).fetchall())
            self.assertEqual([("", 0), ("0:20000", 0)], db.execute(
                "SELECT coverage, contentComplete FROM cash_pool_episode ORDER BY episodeIndex"
            ).fetchall())
            self.assertEqual([(1, 1, 1, 0), (0, 0, 1, 1)], db.execute(
                "SELECT analyticsPending, firebasePending, payoutPending, payoutRetryCount FROM playback_report ORDER BY episodeIndex"
            ).fetchall())
            self.assertEqual([(None, None), (None, None)], db.execute(
                "SELECT watchThresholdAtMillis, naturalEndAtMillis FROM cash_pool_episode"
            ).fetchall())
            self.assertEqual((4567,), db.execute("SELECT coins FROM coin_balance").fetchone())
            self.assertEqual((30, 2), db.execute("SELECT count, claimedTier FROM task_counter").fetchone())
            self.assertEqual((10,), db.execute("SELECT watchBaselineCount FROM withdraw_state").fetchone())

    def test_economy_fresh_install_can_store_a_pending_cash_pool_round(self):
        database = self.open_schema(GENERATED / "economy/EconomyDatabase_Impl.kt")
        with sqlite3.connect(database) as db:
            db.execute(
                "INSERT INTO cash_pool_task_round (periodId, taskId, businessDay, coinEligible) VALUES (?, ?, ?, ?)",
                ("period", "watch_time", 20790, 0),
            )
            self.assertEqual((1, 0, None), db.execute(
                "SELECT id, coinEligible, claimedAtMillis FROM cash_pool_task_round"
            ).fetchone())
        db.close()


if __name__ == "__main__":
    unittest.main()
