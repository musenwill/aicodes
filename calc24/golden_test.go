package main

import (
	"bytes"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// parseGolden applies the three parsing rules the Android app uses (see
// calc24_app/promote.md, section 3.2): a line starting with "# " begins a
// block, blank lines are skipped, every other line is a solution of the
// current block.
func parseGolden(t *testing.T, text string) map[string][]string {
	t.Helper()

	table := make(map[string][]string)
	key := ""
	for _, line := range strings.Split(text, "\n") {
		switch {
		case line == "":
			continue
		case strings.HasPrefix(line, "# "):
			key = strings.TrimPrefix(line, "# ")
			if _, dup := table[key]; dup {
				t.Fatalf("duplicate block header %q", key)
			}
			table[key] = nil
		default:
			if key == "" {
				t.Fatalf("solution %q appears before any header", line)
			}
			table[key] = append(table[key], line)
		}
	}
	return table
}

// TestWriteGoldenFormat checks the block format end to end: the whole
// table parses with the app's three rules and has the agreed shape.
func TestWriteGoldenFormat(t *testing.T) {
	var buf bytes.Buffer
	if _, err := writeGolden(&buf); err != nil {
		t.Fatalf("writeGolden: %v", err)
	}
	out := buf.String()

	if !strings.HasPrefix(out, "# 1 1 1 1\n") {
		t.Errorf("first block must be # 1 1 1 1, got %q", firstLine(out))
	}
	if !strings.HasSuffix(out, "\n\n") {
		t.Errorf("file must end with a blank line, got %q", out[max(0, len(out)-8):])
	}

	table := parseGolden(t, out)
	if len(table) != 1820 {
		t.Errorf("blocks = %d, want 1820", len(table))
	}
	total := 0
	for key, sols := range table {
		for _, s := range sols {
			if !strings.HasPrefix(s, "24 = ") {
				t.Errorf("block %q: solution %q lacks the 24 = prefix", key, s)
			}
		}
		total += len(sols)
	}
	if total != 4469 {
		t.Errorf("total solutions = %d, want 4469", total)
	}

	// Spot checks shared with the app's acceptance list.
	want := map[string][]string{
		"3 3 8 8": {"24 = 8 / (3 - 8 / 3)"},
		"7 7 7 7": nil,
	}
	for key, sols := range want {
		if got := table[key]; !reflect.DeepEqual(got, sols) {
			t.Errorf("block %q = %q, want %q", key, got, sols)
		}
	}
	if got := len(table["1 1 11 13"]); got != 22 {
		t.Errorf("block 1 1 11 13 has %d solutions, want 22", got)
	}
}

func firstLine(s string) string {
	if i := strings.IndexByte(s, '\n'); i >= 0 {
		return s[:i]
	}
	return s
}

func TestWriteGoldenReportsStats(t *testing.T) {
	var buf bytes.Buffer
	got, err := writeGolden(&buf)
	if err != nil {
		t.Fatalf("writeGolden: %v", err)
	}
	want := goldenStats{Hands: 1820, Solvable: 1362, Solutions: 4469, MaxPerHand: 22}
	if got != want {
		t.Errorf("stats = %+v, want %+v", got, want)
	}
}

func TestWriteGoldenRejectsChangedStats(t *testing.T) {
	orig := wantGolden
	wantGolden = goldenStats{Hands: 1}
	defer func() { wantGolden = orig }()

	var buf bytes.Buffer
	_, err := writeGolden(&buf)
	if err == nil {
		t.Fatal("expected an error when the statistics do not match")
	}
	if !strings.Contains(err.Error(), "statistics") {
		t.Errorf("error = %q, want it to mention statistics", err)
	}
}

func TestRunGolden(t *testing.T) {
	path := filepath.Join(t.TempDir(), "nested", "solutions.txt")

	var stdout, stderr bytes.Buffer
	if code := run([]string{"-golden", path}, &stdout, &stderr); code != 0 {
		t.Fatalf("exit code = %d, stderr = %q", code, stderr.String())
	}
	if stdout.String() != "" || stderr.String() != "" {
		t.Errorf("stdout = %q, stderr = %q, want both empty", stdout.String(), stderr.String())
	}

	data, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read %s: %v", path, err)
	}
	var want bytes.Buffer
	if _, err := writeGolden(&want); err != nil {
		t.Fatalf("writeGolden: %v", err)
	}
	if string(data) != want.String() {
		t.Errorf("file content differs from writeGolden output (%d vs %d bytes)", len(data), want.Len())
	}
}

func TestRunGoldenMismatchLeavesNoFile(t *testing.T) {
	orig := wantGolden
	wantGolden = goldenStats{Hands: 1}
	defer func() { wantGolden = orig }()

	path := filepath.Join(t.TempDir(), "solutions.txt")
	var stdout, stderr bytes.Buffer
	if code := run([]string{"-golden", path}, &stdout, &stderr); code != 1 {
		t.Fatalf("exit code = %d, want 1", code)
	}
	if _, err := os.Stat(path); !os.IsNotExist(err) {
		t.Errorf("file %s exists after a failed run (err = %v)", path, err)
	}
	if !strings.Contains(stderr.String(), "statistics") {
		t.Errorf("stderr = %q, want it to mention statistics", stderr.String())
	}
}
