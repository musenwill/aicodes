package main

import (
	"bufio"
	"bytes"
	"fmt"
	"io"
	"os"
	"path/filepath"
)

// goldenStats are the properties of the full answer table. Every number
// follows from Solve over all 1-13 hands, so a change in the solver's
// output breaks writeGolden until wantGolden is updated on purpose.
type goldenStats struct {
	Hands      int // sorted hands with repetition: C(16, 4) = 1820
	Solvable   int
	Solutions  int
	MaxPerHand int
}

var wantGolden = goldenStats{Hands: 1820, Solvable: 1362, Solutions: 4469, MaxPerHand: 22}

// writeGolden writes the answer table consumed by the Android app (format
// defined in calc24_app/promote.md, section 3.2): one block per sorted
// hand, consisting of a "# a b c d" header line, one line per solution and
// a blank line. It fails when the statistics differ from wantGolden.
func writeGolden(w io.Writer) (goldenStats, error) {
	var got goldenStats
	bw := bufio.NewWriter(w)
	for a := 1; a <= 13; a++ {
		for b := a; b <= 13; b++ {
			for c := b; c <= 13; c++ {
				for d := c; d <= 13; d++ {
					sols := Solve([]int{a, b, c, d})
					got.Hands++
					got.Solutions += len(sols)
					if len(sols) > 0 {
						got.Solvable++
					}
					if len(sols) > got.MaxPerHand {
						got.MaxPerHand = len(sols)
					}
					fmt.Fprintf(bw, "# %d %d %d %d\n", a, b, c, d)
					for _, s := range sols {
						fmt.Fprintln(bw, s)
					}
					fmt.Fprintln(bw)
				}
			}
		}
	}
	if err := bw.Flush(); err != nil {
		return got, err
	}
	if got != wantGolden {
		return got, fmt.Errorf("answer table statistics changed: got %+v, want %+v; update wantGolden if the solver change is intended", got, wantGolden)
	}
	return got, nil
}

// writeGoldenFile writes the answer table to path, creating parent
// directories as needed. Nothing is written unless the statistics check
// passes. It returns the process exit code.
func writeGoldenFile(path string, stderr io.Writer) int {
	var buf bytes.Buffer
	if _, err := writeGolden(&buf); err != nil {
		fmt.Fprintln(stderr, "Error:", err)
		return 1
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		fmt.Fprintf(stderr, "Error: %v\n", err)
		return 1
	}
	if err := os.WriteFile(path, buf.Bytes(), 0o644); err != nil {
		fmt.Fprintf(stderr, "Error: %v\n", err)
		return 1
	}
	return 0
}
