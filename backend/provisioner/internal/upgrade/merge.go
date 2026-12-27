// Package upgrade carries a template update into a repository people have already edited.
package upgrade

import (
	"bytes"
	"strings"
)

// MaxMergeLines bounds the quadratic line matching; bigger files are treated as one conflict.
const MaxMergeLines = 10000

// Labels name the two sides in conflict markers.
type Labels struct {
	Ours   string
	Theirs string
}

// Merge3 merges the changes from base to theirs into ours, line by line. Regions both sides
// changed differently are kept with conflict markers, and conflict is true.
func Merge3(base, ours, theirs []byte, labels Labels) ([]byte, bool) {
	b, o, t := splitLines(base), splitLines(ours), splitLines(theirs)
	if len(b) > MaxMergeLines || len(o) > MaxMergeLines || len(t) > MaxMergeLines {
		var out bytes.Buffer
		writeConflict(&out, o, t, labels)
		return out.Bytes(), true
	}
	mo := matches(b, o)
	mt := matches(b, t)

	var out bytes.Buffer
	conflict := false
	i, a, c := 0, 0, 0
	for {
		if i < len(b) && mo[i] == a && mt[i] == c {
			out.WriteString(b[i])
			i, a, c = i+1, a+1, c+1
			continue
		}
		k := i
		for k < len(b) && (mo[k] < 0 || mt[k] < 0) {
			k++
		}
		nextO, nextT := len(o), len(t)
		if k < len(b) {
			nextO, nextT = mo[k], mt[k]
		}
		baseChunk, oursChunk, theirsChunk := b[i:k], o[a:nextO], t[c:nextT]
		switch {
		case equal(oursChunk, baseChunk):
			writeLines(&out, theirsChunk)
		case equal(theirsChunk, baseChunk), equal(oursChunk, theirsChunk):
			writeLines(&out, oursChunk)
		default:
			writeConflict(&out, oursChunk, theirsChunk, labels)
			conflict = true
		}
		if k == len(b) {
			break
		}
		i, a, c = k, nextO, nextT
	}
	return out.Bytes(), conflict
}

func splitLines(content []byte) []string {
	lines := strings.SplitAfter(string(content), "\n")
	if lines[len(lines)-1] == "" {
		lines = lines[:len(lines)-1]
	}
	return lines
}

// matches returns, for each line of a, the index of the line of b it is paired with in a
// longest common subsequence, or -1.
func matches(a, b []string) []int {
	m := make([]int, len(a))
	for i := range m {
		m[i] = -1
	}
	start := 0
	for start < len(a) && start < len(b) && a[start] == b[start] {
		m[start] = start
		start++
	}
	endA, endB := len(a), len(b)
	for endA > start && endB > start && a[endA-1] == b[endB-1] {
		endA--
		endB--
		m[endA] = endB
	}
	n, k := endA-start, endB-start
	if n == 0 || k == 0 {
		return m
	}
	table := make([][]uint32, n+1)
	for i := range table {
		table[i] = make([]uint32, k+1)
	}
	for i := n - 1; i >= 0; i-- {
		for j := k - 1; j >= 0; j-- {
			if a[start+i] == b[start+j] {
				table[i][j] = table[i+1][j+1] + 1
			} else {
				table[i][j] = max(table[i+1][j], table[i][j+1])
			}
		}
	}
	for i, j := 0, 0; i < n && j < k; {
		switch {
		case a[start+i] == b[start+j]:
			m[start+i] = start + j
			i++
			j++
		case table[i+1][j] >= table[i][j+1]:
			i++
		default:
			j++
		}
	}
	return m
}

func equal(a, b []string) bool {
	if len(a) != len(b) {
		return false
	}
	for i := range a {
		if a[i] != b[i] {
			return false
		}
	}
	return true
}

func writeLines(out *bytes.Buffer, lines []string) {
	for _, l := range lines {
		out.WriteString(l)
	}
}

func writeConflict(out *bytes.Buffer, ours, theirs []string, labels Labels) {
	out.WriteString("<<<<<<< " + labels.Ours + "\n")
	writeTerminated(out, ours)
	out.WriteString("=======\n")
	writeTerminated(out, theirs)
	out.WriteString(">>>>>>> " + labels.Theirs + "\n")
}

func writeTerminated(out *bytes.Buffer, lines []string) {
	writeLines(out, lines)
	if n := len(lines); n > 0 && !strings.HasSuffix(lines[n-1], "\n") {
		out.WriteByte('\n')
	}
}
