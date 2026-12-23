// Package epic migrates Slot JSON saves into the Epic Games version of the
// game, which stores its saves in a single SQLite database.
package epic

import (
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"time"

	_ "modernc.org/sqlite"

	"demonicmahjong-slot-migrate/internal/migrate"
)

// RelativePath is the save database location under the user's home directory.
var RelativePath = filepath.Join(
	"AppData", "LocalLow", "Boxed Lightning Games", "Demonic Mahjong", "game.db",
)

// DefaultPath returns the Epic save database path for the current user.
func DefaultPath() (string, error) {
	home, err := os.UserHomeDir()
	if err != nil {
		return "", err
	}
	return filepath.Join(home, RelativePath), nil
}

// Service exposes Epic save operations to the frontend.
type Service struct{}

func NewService() *Service {
	return &Service{}
}

// DetectRequest carries arguments for Detect.
type DetectRequest struct{}

// DetectResponse is the return envelope for Detect.
type DetectResponse struct {
	Path   string `json:"path"`
	Exists bool   `json:"exists"`
}

// Detect reports the Epic save database path and whether it exists.
func (s *Service) Detect(req *DetectRequest) (*DetectResponse, error) {
	_ = req
	path, err := DefaultPath()
	if err != nil {
		return nil, err
	}
	_, statErr := os.Stat(path)
	return &DetectResponse{Path: path, Exists: statErr == nil}, nil
}

// MigrateRequest carries the slot rows to write.
type MigrateRequest struct {
	Selections []migrate.SlotSelection `json:"selections"`
}

// MigrateResponse is the return envelope for Migrate.
type MigrateResponse struct {
	Results    []migrate.Result `json:"results"`
	BackupFile string           `json:"backupFile"`
}

// Migrate writes the selected slots into the Epic save database. The existing
// database is backed up first and updated in place; it is never replaced.
func (s *Service) Migrate(req *MigrateRequest) (*MigrateResponse, error) {
	if req == nil || len(req.Selections) == 0 {
		return nil, errors.New("no selections")
	}
	dbPath, err := DefaultPath()
	if err != nil {
		return nil, err
	}
	results, backup, err := migrateTo(dbPath, req.Selections)
	if err != nil {
		return nil, err
	}
	return &MigrateResponse{Results: results, BackupFile: backup}, nil
}

// migrateTo performs the backup-and-write against an explicit database path.
// It is separated from Migrate so tests can use a temporary database.
func migrateTo(dbPath string, selections []migrate.SlotSelection) ([]migrate.Result, string, error) {
	abs, err := filepath.Abs(dbPath)
	if err != nil {
		return nil, "", err
	}
	if _, err := os.Stat(abs); err != nil {
		return nil, "", fmt.Errorf("epic save database not found: %w", err)
	}

	backup, err := backupDatabase(abs)
	if err != nil {
		return nil, "", fmt.Errorf("backup Epic save database: %w", err)
	}

	dsn := "file:" + filepath.ToSlash(abs) + "?mode=rw&_pragma=busy_timeout(5000)"
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, backup, err
	}
	defer db.Close()
	db.SetMaxOpenConns(1)

	results := make([]migrate.Result, 0, len(selections))
	for _, selection := range selections {
		results = append(results, migrateOne(db, abs, backup, selection))
	}
	return results, backup, nil
}

func migrateOne(db *sql.DB, dbPath, backup string, selection migrate.SlotSelection) migrate.Result {
	result := migrate.Result{
		ID:         selection.ID,
		SlotIndex:  selection.SlotIndex,
		TargetFile: dbPath,
		BackupFile: backup,
	}
	if selection.SlotIndex < 0 || selection.SlotIndex > 2 {
		result.Error = "invalid slotIndex (must be 0, 1 or 2)"
		return result
	}
	if !json.Valid([]byte(selection.JSONString)) {
		result.Error = "source is not valid JSON"
		return result
	}

	ids, existingVersion, err := existingSlots(db, selection.SlotIndex)
	if err != nil {
		result.Error = err.Error()
		return result
	}
	if len(ids) > 1 {
		result.Error = fmt.Sprintf(
			"found %d rows for Slot%d; refusing to guess which one to overwrite",
			len(ids), selection.SlotIndex,
		)
		return result
	}
	if existingVersion > 0 && saveVersion(selection.JSONString) > 0 &&
		existingVersion > saveVersion(selection.JSONString) {
		result.Error = fmt.Sprintf(
			"target save version %d is newer than source version %d; refusing to downgrade",
			existingVersion, saveVersion(selection.JSONString),
		)
		return result
	}

	tx, err := db.Begin()
	if err != nil {
		result.Error = err.Error()
		return result
	}
	if len(ids) == 1 {
		_, err = tx.Exec("UPDATE slot SET jsonString = ? WHERE id = ?", selection.JSONString, ids[0])
	} else {
		_, err = tx.Exec(
			"INSERT INTO slot (slotIndex, userAccount, jsonString) VALUES (?, '', ?)",
			selection.SlotIndex, selection.JSONString,
		)
	}
	if err != nil {
		_ = tx.Rollback()
		result.Error = err.Error()
		return result
	}

	var integrity string
	if err := tx.QueryRow("PRAGMA integrity_check").Scan(&integrity); err != nil {
		_ = tx.Rollback()
		result.Error = "integrity check failed: " + err.Error()
		return result
	}
	if integrity != "ok" {
		_ = tx.Rollback()
		result.Error = "integrity check failed: " + integrity
		return result
	}
	if err := tx.Commit(); err != nil {
		result.Error = err.Error()
		return result
	}

	var readBack string
	if err := db.QueryRow(
		"SELECT jsonString FROM slot WHERE slotIndex = ? ORDER BY id LIMIT 1",
		selection.SlotIndex,
	).Scan(&readBack); err != nil {
		result.Error = "verify read-back: " + err.Error()
		return result
	}
	if readBack != selection.JSONString {
		result.Error = "verify read-back: content differs"
		return result
	}

	result.Success = true
	return result
}

func existingSlots(db *sql.DB, slotIndex int) ([]int64, int, error) {
	rows, err := db.Query("SELECT id, jsonString FROM slot WHERE slotIndex = ? ORDER BY id", slotIndex)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()

	var ids []int64
	version := 0
	for rows.Next() {
		var id int64
		var jsonString string
		if err := rows.Scan(&id, &jsonString); err != nil {
			return nil, 0, err
		}
		ids = append(ids, id)
		if v := saveVersion(jsonString); v > version {
			version = v
		}
	}
	return ids, version, rows.Err()
}

func saveVersion(jsonString string) int {
	var save struct {
		Version int `json:"Version"`
	}
	if err := json.Unmarshal([]byte(jsonString), &save); err != nil {
		return 0
	}
	return save.Version
}

// backupDatabase copies game.db and its WAL side files next to the original.
func backupDatabase(dbPath string) (string, error) {
	stamp := time.Now().Format("20060102_150405")
	base := fmt.Sprintf("%s.%s", dbPath, stamp)
	for i := 1; ; i++ {
		if _, err := os.Stat(base + ".bak"); errors.Is(err, os.ErrNotExist) {
			break
		} else if err != nil {
			return "", err
		}
		base = fmt.Sprintf("%s.%s.%d", dbPath, stamp, i)
	}

	for _, suffix := range []string{"", "-wal", "-shm"} {
		src := dbPath + suffix
		if _, err := os.Stat(src); errors.Is(err, os.ErrNotExist) {
			continue
		} else if err != nil {
			return "", err
		}
		if err := copyFile(src, base+suffix+".bak"); err != nil {
			return "", err
		}
	}
	return base + ".bak", nil
}

func copyFile(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()

	out, err := os.Create(dst)
	if err != nil {
		return err
	}
	defer out.Close()

	if _, err := io.Copy(out, in); err != nil {
		return err
	}
	return out.Sync()
}
