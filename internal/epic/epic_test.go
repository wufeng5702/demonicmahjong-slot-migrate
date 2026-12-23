package epic

import (
	"database/sql"
	"os"
	"path/filepath"
	"strings"
	"testing"

	_ "modernc.org/sqlite"

	"demonicmahjong-slot-migrate/internal/migrate"
)

func newTestDB(t *testing.T) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), "game.db")
	db, err := sql.Open("sqlite", "file:"+filepath.ToSlash(path))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()

	statements := []string{
		`CREATE TABLE slot (id INTEGER PRIMARY KEY, slotIndex INTEGER, userAccount TEXT, jsonString TEXT)`,
		`CREATE TABLE config (id INTEGER PRIMARY KEY, userAccount TEXT, jsonString TEXT, updatedAt INTEGER)`,
		`CREATE TABLE backup (id INTEGER PRIMARY KEY, userAccount TEXT, slot0 TEXT, slot1 TEXT, slot2 TEXT, config TEXT, insertedAt INTEGER)`,
		`CREATE TABLE version (id INTEGER)`,
	}
	for _, statement := range statements {
		if _, err := db.Exec(statement); err != nil {
			t.Fatal(err)
		}
	}
	return path
}

func execSQL(t *testing.T, path, query string, args ...any) {
	t.Helper()
	db, err := sql.Open("sqlite", "file:"+filepath.ToSlash(path))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	if _, err := db.Exec(query, args...); err != nil {
		t.Fatal(err)
	}
}

func queryString(t *testing.T, path, query string, args ...any) string {
	t.Helper()
	db, err := sql.Open("sqlite", "file:"+filepath.ToSlash(path))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	var value string
	if err := db.QueryRow(query, args...).Scan(&value); err != nil {
		t.Fatal(err)
	}
	return value
}

func TestMigrateUpdatesExistingSlotAndBacksUp(t *testing.T) {
	path := newTestDB(t)
	oldJSON := `{"Version":9,"Payload":"old"}`
	newJSON := `{"Version":9,"Payload":"new"}`
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, 'acc', ?)`, oldJSON)

	results, backup, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 0, JSONString: newJSON},
	})
	if err != nil {
		t.Fatal(err)
	}
	if len(results) != 1 || !results[0].Success {
		t.Fatalf("expected success, got %+v", results)
	}
	if _, err := os.Stat(backup); err != nil {
		t.Fatalf("backup missing: %v", err)
	}
	if got := queryString(t, path, `SELECT jsonString FROM slot WHERE slotIndex = 0`); got != newJSON {
		t.Fatalf("slot not updated: %s", got)
	}
}

func TestMigrateInsertsMissingSlot(t *testing.T) {
	path := newTestDB(t)
	newJSON := `{"Version":9,"Payload":"new"}`

	results, _, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 1, JSONString: newJSON},
	})
	if err != nil {
		t.Fatal(err)
	}
	if !results[0].Success {
		t.Fatalf("expected success, got %+v", results[0])
	}
	if got := queryString(t, path, `SELECT jsonString FROM slot WHERE slotIndex = 1`); got != newJSON {
		t.Fatalf("slot not inserted: %s", got)
	}
}

func TestMigrateRejectsInvalidJSON(t *testing.T) {
	path := newTestDB(t)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, '', '{"Version":9}')`)

	results, _, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 0, JSONString: "not json"},
	})
	if err != nil {
		t.Fatal(err)
	}
	if results[0].Success || results[0].Error == "" {
		t.Fatalf("expected failure, got %+v", results[0])
	}
	if got := queryString(t, path, `SELECT jsonString FROM slot WHERE slotIndex = 0`); got != `{"Version":9}` {
		t.Fatalf("database changed on invalid input: %s", got)
	}
}

func TestMigrateRefusesAmbiguousRows(t *testing.T) {
	path := newTestDB(t)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, 'a', '{"Version":9}')`)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, 'b', '{"Version":9}')`)

	results, _, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 0, JSONString: `{"Version":9,"Payload":"new"}`},
	})
	if err != nil {
		t.Fatal(err)
	}
	if results[0].Success || !strings.Contains(results[0].Error, "found 2 rows") {
		t.Fatalf("expected ambiguity error, got %+v", results[0])
	}
}

func TestMigrateRefusesVersionDowngrade(t *testing.T) {
	path := newTestDB(t)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, '', '{"Version":10}')`)

	results, _, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 0, JSONString: `{"Version":9,"Payload":"new"}`},
	})
	if err != nil {
		t.Fatal(err)
	}
	if results[0].Success || !strings.Contains(results[0].Error, "newer than source") {
		t.Fatalf("expected downgrade error, got %+v", results[0])
	}
}

func TestMigrateMultipleSlotsCreatesOneBackup(t *testing.T) {
	path := newTestDB(t)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (0, '', '{"Version":9}')`)
	execSQL(t, path, `INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (1, '', '{"Version":9}')`)

	results, backup, err := migrateTo(path, []migrate.SlotSelection{
		{ID: 1, SlotIndex: 0, JSONString: `{"Version":9,"Payload":"a"}`},
		{ID: 2, SlotIndex: 1, JSONString: `{"Version":9,"Payload":"b"}`},
	})
	if err != nil {
		t.Fatal(err)
	}
	if len(results) != 2 || !results[0].Success || !results[1].Success {
		t.Fatalf("expected two successful results, got %+v", results)
	}
	if results[0].BackupFile != backup || results[1].BackupFile != backup {
		t.Fatalf("results should share the same backup, got %q and %q (want %q)",
			results[0].BackupFile, results[1].BackupFile, backup)
	}

	backups, err := filepath.Glob(filepath.Join(filepath.Dir(path), "game.db.*.bak"))
	if err != nil {
		t.Fatal(err)
	}
	if len(backups) != 1 {
		t.Fatalf("expected exactly one backup file, got %d: %v", len(backups), backups)
	}
}
