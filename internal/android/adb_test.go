package android

import (
	"os"
	"path/filepath"
	"testing"
)

func TestIsSQLiteFile(t *testing.T) {
	dir := t.TempDir()

	valid := filepath.Join(dir, "valid.db")
	content := append([]byte("SQLite format 3\x00"), make([]byte, 100)...)
	if err := os.WriteFile(valid, content, 0o644); err != nil {
		t.Fatal(err)
	}
	if !isSQLiteFile(valid) {
		t.Errorf("expected a file with the SQLite header to be accepted")
	}

	invalid := filepath.Join(dir, "invalid.db")
	if err := os.WriteFile(invalid, []byte("not a database"), 0o644); err != nil {
		t.Fatal(err)
	}
	if isSQLiteFile(invalid) {
		t.Errorf("expected a non-SQLite file to be rejected")
	}

	if isSQLiteFile(filepath.Join(dir, "missing.db")) {
		t.Errorf("expected a missing file to be rejected")
	}
}
