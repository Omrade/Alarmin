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


def schema(db, version, extensions=False):
    for table in ("alarms", "tasks", "settings"):
        fields = []
        for name, kind in columns(table):
            constraint = ""
            if name == "_id":
                constraint = " PRIMARY KEY" + (" CHECK(_id=1)" if table == "settings" else " AUTOINCREMENT")
            fields.append(name + " " + kind + constraint)
        db.execute(f"CREATE TABLE {table} ({','.join(fields)})")
    if version >= 34:
        db.execute(events_ddl())
    if extensions or version >= 35:
        for field in ("STRENGTH", "RAMP"):
            db.execute("ALTER TABLE alarms ADD COLUMN " + LITERALS[field] + " INTEGER DEFAULT 0")
    db.execute(f"PRAGMA user_version={version}")


class SnapshotContract(unittest.TestCase):
    def test_java_projections(self):
        for table, field, size in (("alarms", "ALARM", 28), ("tasks", "TASK", 15), ("settings", "SETTINGS", 23)):
            actual = [name for name, _ in columns(table)]
            self.assertEqual(len(actual), size)
            self.assertEqual(actual, array(field + "_COLUMNS"))
        self.assertIn("DATABASE_VERSION = 35", source("database/DatabaseManager"))
        self.assertIn("mode", LITERALS["MODE"])

    def test_legacy_to_current_fields(self):
        for version, extended in ((33, False), (34, False), (34, True), (35, True)):
            with self.subTest(version=version, extended=extended), closing(sqlite3.connect(":memory:")) as src, \
                    closing(sqlite3.connect(":memory:")) as dst:
                schema(src, version, extended)
                schema(dst, 35)
                src.execute("INSERT INTO alarms(_id,name,vibrate_pattern_text) VALUES (0,'Template','0 250 200 321')")
                src.execute("INSERT INTO alarms(_id,state_id,repeat_id,next_millis,insert_datetime) "
                            "VALUES (9,2,25,1900000000123,'2026-12-27T07:01:02.321000000+00:00')")
                src.execute("INSERT INTO alarms(_id) VALUES (95)")
                src.execute("DELETE FROM alarms WHERE _id=95")
                if extended:
                    src.execute("UPDATE alarms SET vibration_strength_percent=72,vibration_ramp_seconds=23 WHERE _id=9")
                src.execute("INSERT INTO tasks(_id,name,notify_next_millis) VALUES (1,'Запись',1900000100789)")
                if version >= 34:
                    src.execute("INSERT INTO events(_id,event_key,title,month,day,year,yearly,reminder,calendar_dirty) "
                                "VALUES (1,'fixture','Test',2,29,0,1,1,1)")
                for table in ("alarms", "settings", "tasks", "events"):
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
