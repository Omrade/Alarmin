"""Host SQLite contract checks for Alarmin. Run DatabaseProbe separately on Android."""
from contextlib import closing
from pathlib import Path
import re
import sqlite3
import unittest

JAVA = Path(__file__).resolve().parents[1] / "SOURCE/app/src/main/java/com/omrade/alarmin"


def source(name):
    return (JAVA / f"{name}.java").read_text(encoding="utf-8-sig")


SNAPSHOTS = source("database/DatabaseSnapshots")
LITERALS = dict(re.findall(r'\bString (\w+) = "([^"]+)"', SNAPSHOTS))


def array(key):
    body = re.search(r"\b" + key + r" = \{(.*?)\};", SNAPSHOTS, re.S).group(1)
    return [LITERALS.get(x.strip(), x.strip().strip('"')) for x in body.split(",")]


def columns(table):
    # TableInfo takes names and declared types directly from these ColumnInfo calls.
    text = source("tables/" + table.title() + "Table")
    names = dict(re.findall(r'\bString (\w+)\s*=\s*"([^"]+)"', text + source("tables/CustomTable") + source("RepeatData")))
    return [(names[k], t) for k, t in re.findall(r'new ColumnInfo\((\w+), "(\w+)"', text)]


def events_ddl():
    body = source("events/EventStore").split('db.execSQL("CREATE TABLE', 1)[1].split('");', 1)[0]
    return "CREATE TABLE" + "".join(re.findall(r'"([^"]*)"', '"' + body + '"'))


def migrate_history(db):
    body = source("clock/StopwatchHistory").split('db.execSQL("CREATE TABLE', 1)[1].split('");', 1)[0]
    db.execute("CREATE TABLE" + "".join(re.findall(r'"([^"]*)"', '"' + body + '"')))
    db.execute("PRAGMA user_version=37")


def migrate_tasks(db):
    ddl = re.search(r'db.execSQL\("(ALTER TABLE tasks ADD COLUMN )" \+ column \+ "(.*?)"\);', SNAPSHOTS)
    for field in array("TASK_METADATA"):
        db.execute(ddl[1] + field + ddl[2])
    db.execute("PRAGMA user_version=36")


def schema(db, version, extensions=False):
    # Alpha 3 kept the same base table definitions as 33/34, plus events and two extensions.
    frozen = Path(__file__).with_name("alpha3_schema.sql").read_text(encoding="utf-8-sig")
    db.executescript(frozen.split("CREATE TABLE IF NOT EXISTS events", 1)[0])
    if version >= 34:
        db.execute(events_ddl())
    if extensions or version >= 35:
        for field in ("STRENGTH", "RAMP"):
            db.execute("ALTER TABLE alarms ADD COLUMN " + LITERALS[field] + " INTEGER DEFAULT 0")
    db.execute(f"PRAGMA user_version={version}")
    if version >= 36:
        migrate_tasks(db)
    if version >= 37:
        migrate_history(db)


class SnapshotContract(unittest.TestCase):
    def test_java_projections(self):
        for table, field, size in (("alarms", "ALARM", 28), ("tasks", "TASK", 15), ("settings", "SETTINGS", 23)):
            actual = [name for name, _ in columns(table)]
            self.assertEqual(len(actual), size)
            self.assertEqual(actual, array(field + "_COLUMNS"))
        self.assertIn("DATABASE_VERSION = 37", source("database/DatabaseManager"))
        self.assertIn("mode", LITERALS["MODE"])

    def test_legacy_to_current_fields(self):
        for version, extended in ((33, False), (34, False), (34, True), (35, True), (36, True), (37, True)):
            with self.subTest(version=version, extended=extended), closing(sqlite3.connect(":memory:")) as src, \
                    closing(sqlite3.connect(":memory:")) as dst:
                schema(src, version, extended)
                schema(dst, 37)
                src.execute("INSERT INTO alarms(_id,name,vibrate_pattern_text) VALUES (0,'Template','0 250 200 321')")
                src.execute("INSERT INTO alarms(_id,state_id,repeat_id,next_millis,insert_datetime) "
                            "VALUES (9,2,25,1900000000123,'2026-12-27T07:01:02.321000000+00:00')")
                src.execute("INSERT INTO alarms(_id) VALUES (95)")
                src.execute("DELETE FROM alarms WHERE _id=95")
                if extended:
                    src.execute("UPDATE alarms SET vibration_strength_percent=72,vibration_ramp_seconds=23 WHERE _id=9")
                src.execute("INSERT INTO tasks(_id,name,notify_next_millis) VALUES (1,'Запись',1900000100789)")
                if version >= 36:
                    src.execute("INSERT INTO tasks(_id,name,parent_id,due_day,trashed_at,trashed_by) "
                                "VALUES (2,'Подзадача',1,20000,1900000000000,2)")
                if version >= 34:
                    src.execute("INSERT INTO events(_id,event_key,title,month,day,year,yearly,reminder,calendar_dirty) "
                                "VALUES (1,'fixture','Test',2,29,0,1,1,1)")
                if version >= 37:
                    src.execute("INSERT INTO stopwatch_history VALUES "
                                "(8,'7edfce62-eab9-4b79-b9bc-311a66a1d1b3','Замер',1900000100789,'1:6789:-1:-1:1:321:6789')")
                for table in ("alarms", "settings", "tasks", "events", "stopwatch_history"):
                    if version < 37 and table == "stopwatch_history":
                        self.assertEqual(dst.execute("SELECT COUNT(*) FROM stopwatch_history").fetchone(), (0,))
                        continue
                    if version == 33 and table == "events":
                        self.assertEqual(dst.execute("SELECT COUNT(*) FROM events").fetchone(), (0,))
                        continue
                    fields = [r[1] for r in src.execute(f"PRAGMA table_info({table})")]
                    values = list(src.execute(f"SELECT * FROM {table} ORDER BY _id"))
                    placeholders = ",".join("?" * len(fields))
                    dst.executemany(f"INSERT INTO {table}({','.join(fields)}) VALUES({placeholders})", values)
                    self.assertEqual(values, list(dst.execute(f"SELECT {','.join(fields)} FROM {table} ORDER BY _id")))
                # Exercise the exact SQL used to prevent reuse of deleted IDs.
                for raw in re.findall(r'to\.execSQL\((".*?"), new Object\[\]', SNAPSHOTS, re.S):
                    statement = "".join(re.findall(r'"([^"]+)"', raw))
                    args = ("alarms", 95, "alarms") if statement.startswith("INSERT") else (95, "alarms")
                    dst.execute(statement, args)
                self.assertEqual(dst.execute("INSERT INTO alarms(name) VALUES ('next')").lastrowid, 96)
                self.assertEqual(dst.execute("PRAGMA integrity_check").fetchall(), [("ok",)])

    def test_alpha3_migration_and_rollback(self):
        with closing(sqlite3.connect(":memory:")) as src, closing(sqlite3.connect(":memory:")) as dst, \
                closing(sqlite3.connect(":memory:")) as failure:
            schema(src, 35)
            src.execute("INSERT INTO tasks(_id,name) VALUES (0,'Шаблон')")
            src.execute("INSERT INTO tasks(_id,name,state_id,repeat_id,lock_flag,notify_next_millis) "
                        "VALUES (3,'Активная',1,25,1,1900000000001),(4,'Готово',0,0,0,0)")
            src.execute("INSERT INTO tasks(_id) VALUES (94)")
            src.execute("DELETE FROM tasks WHERE _id=94")
            src.commit()
            src.backup(dst)
            src.backup(failure)
            before = list(src.execute("SELECT * FROM tasks ORDER BY _id"))
            with dst:
                dst.execute("BEGIN")
                migrate_tasks(dst)
            self.assertEqual(list(dst.execute("SELECT * FROM tasks ORDER BY _id")),
                             [row + (0, 0, 0, 0) for row in before])
            self.assertEqual(dst.execute("PRAGMA integrity_check").fetchone(), ("ok",))
            self.assertEqual(dst.execute("PRAGMA user_version").fetchone(), (36,))
            self.assertEqual(dst.execute("INSERT INTO tasks(name) VALUES ('next')").lastrowid, 95)
            failure.execute("ALTER TABLE tasks ADD COLUMN trashed_at INTEGER DEFAULT 0")
            with self.assertRaisesRegex(sqlite3.OperationalError, "duplicate column name"), failure:
                failure.execute("BEGIN")
                migrate_tasks(failure)
            self.assertEqual(list(failure.execute("SELECT * FROM tasks ORDER BY _id")), [row + (0,) for row in before])
            self.assertEqual(failure.execute("PRAGMA user_version").fetchone(), (35,))
            self.assertEqual(src.execute("PRAGMA user_version").fetchone(), (35,))
            self.assertEqual(list(src.execute("SELECT * FROM tasks ORDER BY _id")), before)

    def test_alpha4_migration_and_rollback(self):
        with closing(sqlite3.connect(":memory:")) as src, closing(sqlite3.connect(":memory:")) as failure:
            schema(src, 36)
            src.execute("INSERT INTO tasks(_id,parent_id,due_day,trashed_at,trashed_by) "
                        "VALUES(1,0,20001,0,0),(2,1,20002,1800000000010,2)")
            src.execute("INSERT INTO alarms(_id,name) VALUES(0,'Шаблон'),(8,'Работа')")
            src.execute("INSERT INTO settings(_id,widget_transp_percent) VALUES(1,70)")
            src.execute("INSERT INTO events(_id,event_key,title,month,day,year,yearly,reminder) "
                        "VALUES(1,'qa','Год',2,29,0,1,1)")
            src.commit()
            src.backup(failure)
            def existing(db):
                return [list(db.execute(f"SELECT * FROM {table} ORDER BY _id"))
                        for table in ("tasks", "alarms", "settings", "events")]
            before = existing(src)
            with src:
                src.execute("BEGIN")
                migrate_history(src)
            self.assertEqual(src.execute("PRAGMA user_version").fetchone(), (37,))
            self.assertEqual(before, existing(src))
            self.assertEqual([r[1] for r in src.execute("PRAGMA table_info(stopwatch_history)")],
                             array("HISTORY_COLUMNS"))
            self.assertEqual(src.execute("SELECT count(*) FROM stopwatch_history").fetchone(), (0,))
            failure.execute("CREATE TABLE stopwatch_history (test TEXT)")
            failure.execute("INSERT INTO stopwatch_history VALUES ('original')")
            failure.commit()
            with self.assertRaisesRegex(sqlite3.OperationalError, "already exists"), failure:
                failure.execute("BEGIN")
                migrate_history(failure)
            self.assertEqual(failure.execute("PRAGMA user_version").fetchone(), (36,))
            self.assertEqual(failure.execute("SELECT test FROM stopwatch_history").fetchone(), ("original",))
            self.assertEqual(before, existing(failure))

    def test_history_identity_order_and_delete(self):
        with closing(sqlite3.connect(":memory:")) as db:
            schema(db, 37)
            key = "77cd52aa-69e3-48d0-b738-e3566f0b5db4"
            other = "77cd52aa-69e3-48d0-b738-e3566f0b5db5"
            value = "1:1234:-1:-1:234:1001"
            insert = "INSERT INTO stopwatch_history(run_id,title,saved_at,snapshot) VALUES(?,?,?,?)"
            db.execute(insert, (key, "Замер", 20, value))
            for invalid in [(key, "Повтор", 30, value), (other, " ", 35, value),
                            (other, "Пусто", 40, ""), (other, "Дата", -1, value)]:
                with self.assertRaises(sqlite3.IntegrityError):
                    db.execute(insert, invalid)
            db.execute(insert, (other, "Второй запуск", 10, value))
            db.execute(insert, (key, "Новый круг", 20, value + ":1123"))
            db.execute(insert, (key, "Дальше", 30, "1:1250:-1:-1:234:1001:1123"))
            def ids():
                return list(db.execute("SELECT _id FROM stopwatch_history ORDER BY saved_at DESC,_id DESC"))
            self.assertEqual(ids(), [(4,), (3,), (1,), (2,)])
            db.execute("DELETE FROM stopwatch_history WHERE _id=1")
            self.assertEqual(ids(), [(4,), (3,), (2,)])
            self.assertEqual(db.execute("PRAGMA integrity_check").fetchall(), [("ok",)])

    def test_task_hierarchy(self):
        # Exercise the actual production snapshot validator, not a duplicate Python predicate.
        body = SNAPSHOTS.split("String INVALID_TASK =", 1)[1].split(";", 1)[0]
        invalid = "".join(re.findall(r'"([^"]+)"', body))
        with closing(sqlite3.connect(":memory:")) as db:
            schema(db, 36)
            db.execute("INSERT INTO tasks(_id,parent_id) VALUES (0,0),(1,0),(2,1),(3,1),(4,1),(5,0)")
            db.commit()
            for mutation in ("parent_id=1 WHERE _id=1", "parent_id=2 WHERE _id=3", "parent_id=9 WHERE _id=2",
                             "trashed_at=1,trashed_by=1 WHERE _id=1", "trashed_at=1,trashed_by=1 WHERE _id=2",
                             "trashed_at=3,trashed_by=0 WHERE _id=0", "due_day=20000 WHERE _id=0",
                             "trashed_by=2 WHERE _id=2", "due_day=3000000 WHERE _id=3", "due_day=1.5 WHERE _id=3"):
                with self.subTest(mutation=mutation):
                    db.execute("UPDATE tasks SET " + mutation)
                    self.assertEqual(db.execute(invalid).fetchone(), (1,))
                    db.rollback()
            db.execute("UPDATE tasks SET trashed_at=7,trashed_by=2 WHERE _id=2")
            db.execute("UPDATE tasks SET trashed_at=8,trashed_by=1 WHERE trashed_at=0 AND (_id=1 OR parent_id=1)")
            self.assertIsNone(db.execute(invalid).fetchone())
            db.commit()
            db.execute("UPDATE tasks SET trashed_at=0,trashed_by=0 WHERE trashed_by=1")
            self.assertEqual(list(db.execute("SELECT _id FROM tasks WHERE trashed_at>0")), [(2,)])
            self.assertIsNone(db.execute(invalid).fetchone())
            db.rollback()
            db.execute("UPDATE tasks SET trashed_at=0,trashed_by=0 WHERE _id=1")
            db.execute("UPDATE tasks SET trashed_by=_id WHERE trashed_by=1")
            db.execute("UPDATE tasks SET trashed_at=0,trashed_by=0 WHERE _id=3")
            self.assertEqual(list(db.execute("SELECT _id FROM tasks WHERE trashed_at>0 ORDER BY _id")), [(2,), (4,)])
            self.assertIsNone(db.execute(invalid).fetchone())
            condition = re.search(r'"( AND lock_flag=0 AND NOT EXISTS [^"]+)"', source("tasks/TaskReminders"))[1]
            db.execute("UPDATE tasks SET lock_flag=1 WHERE _id=5")
            db.execute("UPDATE tasks SET state_id=0,trashed_at=9,trashed_by=_id WHERE _id>0 AND trashed_at=0" + condition)
            self.assertEqual(list(db.execute("SELECT _id FROM tasks WHERE trashed_at=9")), [(3,)])
            self.assertIsNone(db.execute(invalid).fetchone())

    def test_events(self):
        with closing(sqlite3.connect(":memory:")) as db:
            db.execute(events_ddl())
            self.assertEqual([r[1] for r in db.execute("PRAGMA table_info(events)")], array("EVENT_COLUMNS"))
            insert = "INSERT INTO events(event_key,title,month,day,year,yearly,reminder) VALUES (?,?,?,?,?,?,1)"
            db.execute(insert, ("yearless", "Leap", 2, 29, 0, 1))
            for invalid in [("yearless", "Duplicate", 1, 1, 2025, 0), ("blank", " ", 2, 28, 2026, 1),
                            ("month", "Invalid", 13, 1, 2026, 1), ("once", "No year", 2, 28, 0, 0)]:
                with self.assertRaises(sqlite3.IntegrityError):
                    db.execute(insert, invalid)

    def test_exported_option_columns_and_flags(self):
        fields = array("EXPORTED_OPTIONS")
        self.assertEqual(len(fields), len(set(fields)))
        self.assertEqual(fields[:7], ["expressive_notification_flags", "alarm_skip_upcoming",
                                      "alarm_wake_screen", "alarm_auto_new", "alarm_auto_edit",
                                      "alarm_notice_lead", "alarm_notice_after"])
        self.assertTrue({"alarmin_" + key for key in array("UI_OPTIONS")} <= set(fields))
        with closing(sqlite3.connect(":memory:")) as db:
            schema(db, 35)
            for name in fields:
                kind = "TEXT" if name in {"appearance_mode", "calendar_origin", "locale_code"} else "INTEGER"
                db.execute("ALTER TABLE settings ADD COLUMN " + name + " " + kind)
            db.execute("INSERT OR IGNORE INTO settings (_id) VALUES (1)")
            for density in range(3):
                for flags in range(8):
                    mask = (density << 3) | flags
                    db.execute("UPDATE settings SET expressive_notification_flags=?", (mask,))
                    value, = db.execute("SELECT expressive_notification_flags FROM settings").fetchone()
                    self.assertEqual((value >> 3, value & 7), (density, flags))
            self.assertEqual(db.execute("PRAGMA integrity_check").fetchone(), ("ok",))


if __name__ == "__main__":
    print("Host SQLite", sqlite3.sqlite_version)
    unittest.main(verbosity=2)
