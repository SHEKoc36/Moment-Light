"""Exercise the production migration SQL against old SQLite files on the desktop."""
import pathlib
import re
import sqlite3
import time

source = (pathlib.Path(__file__).resolve().parents[1] / "src/io/github/shekoc36/momentlight/Store.java").read_text(encoding="utf-8-sig")
migration = source.split("public void onUpgrade", 1)[1].split("private void createPcClock", 1)[0]
tables = source.split("private void createReminderTables", 1)[1].split("public void onUpgrade", 1)[0]
statements = re.findall(r'db\.execSQL\("([^"\\]*)"', migration)
table_statements = re.findall(r'db\.execSQL\("([^"\\]*)"', tables)
link_sql = re.search(r'db\.execSQL\("(CREATE TABLE IF NOT EXISTS capsule_links[^"\\]*)"', source).group(1)
clock_method = source.split("private void createPcClock", 1)[1].split("private void createLinkTable", 1)[0]
clock_statements = re.findall(r'db\.execSQL\("([^"\\]*)"', clock_method)
assert len(clock_statements) == 5
assert len(statements) == 7, "Review migration test when production migration changes"
now = int(time.time() * 1000)
old_schema = """CREATE TABLE capsules(id INTEGER PRIMARY KEY AUTOINCREMENT,
body TEXT NOT NULL,category TEXT NOT NULL,schedule TEXT NOT NULL,
created INTEGER NOT NULL,due INTEGER NOT NULL,status TEXT NOT NULL DEFAULT 'pending')"""
records = [
    (1, "没被覆盖的构思：'引号' 💡", "点子", "明晚", 1, now + 86400000, "pending"),
    (2, "已经完成的期待", "电影", "明晚", 2, now + 86400000, "done"),
    (3, "旧随机胶囊", "其他", "随机掉落", 3, now + 86400000, "pending"),
    (4, "过期预约进入回访而非集中重发", "电影", "明晚", 4, now - 86400000, "pending"),
]
checks = 0
for version in (1, 2):
    db = sqlite3.connect(":memory:")
    db.execute("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL UNIQUE)")
    db.execute(old_schema)
    db.execute("INSERT INTO categories(name) VALUES('我的分类')")
    if version == 2:
        db.execute("INSERT INTO categories(name) VALUES('其他')")
    db.executemany("INSERT INTO capsules VALUES(?,?,?,?,?,?,?)", records)
    with db:
        for index, sql in enumerate(statements):
            if index == 0 and version == 2:
                continue  # Production oldV < 2 branch.
            db.execute(sql, (now,) if "due>?" in sql else ())
        for sql in table_statements:
            db.execute(sql)
        db.execute(link_sql)
        for sql in clock_statements:
            db.execute(sql)
        db.execute("PRAGMA user_version=5")
    assert db.execute("SELECT id,body,category,schedule,created,due,status FROM capsules ORDER BY id").fetchall() == records
    assert db.execute("SELECT DISTINCT kind FROM capsules").fetchall() == [("action",)]
    assert db.execute("SELECT id,first_pending FROM capsules ORDER BY id").fetchall() == [(1, 1), (2, 0), (3, 0), (4, 0)]
    assert db.execute("SELECT COUNT(*) FROM capsules WHERE next_due!=due OR last_notified!=0 OR notify_count!=0").fetchone() == (0,)
    assert {row[0] for row in db.execute("SELECT name FROM categories")} == {"我的分类", "其他"}
    assert db.execute("SELECT COUNT(*) FROM reminder_history").fetchone() == (0,)
    assert db.execute("SELECT COUNT(*) FROM reminder_runtime").fetchone() == (0,)
    assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
    assert db.execute("SELECT COUNT(*) FROM capsule_links").fetchone() == (0,)
    assert db.execute("SELECT COUNT(*) FROM pc_clock").fetchone() == (4,)
    db.execute("UPDATE capsules SET body='updated' WHERE id=1")
    assert db.execute("SELECT modified FROM pc_clock WHERE native_id='1'").fetchone()[0] > 0
    db.execute("DELETE FROM capsules WHERE id=4")
    assert db.execute("SELECT modified FROM pc_clock WHERE native_id='4'").fetchone()[0] > 0
    checks += 12
    db.close()
print(f"PASS: {checks} SQLite migration/clock checks using production SQL (v1/v2 -> v5)")
