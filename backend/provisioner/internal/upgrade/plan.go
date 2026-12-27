package upgrade

import (
	"bytes"
	"io/fs"
	"sort"
)

// File is one generated or committed file.
type File struct {
	Path    string
	Content []byte
	Mode    fs.FileMode
}

// Change is what the pull request does to one path.
type Change struct {
	Path     string
	Content  []byte
	Mode     fs.FileMode
	Delete   bool
	Conflict bool
}

// Outcome lists the changes plus files the update could not touch.
type Outcome struct {
	Changes []Change
	// Kept are files the template changed but the repository edited too, and that could not
	// be merged as text (binary files), or that the template removed after they were edited.
	Kept []string
}

// Plan compares base (what the repository was generated from), theirs (what the new template
// version generates) and ours (what the repository holds now).
func Plan(base, theirs []File, ours map[string][]byte, labels Labels) Outcome {
	b := index(base)
	t := index(theirs)
	paths := make([]string, 0, len(b)+len(t))
	for p := range b {
		paths = append(paths, p)
	}
	for p := range t {
		if _, ok := b[p]; !ok {
			paths = append(paths, p)
		}
	}
	sort.Strings(paths)

	var out Outcome
	for _, p := range paths {
		bf, inBase := b[p]
		tf, inTheirs := t[p]
		o, inOurs := ours[p]
		if inBase && inTheirs && bytes.Equal(bf.Content, tf.Content) {
			continue
		}
		if !inTheirs {
			switch {
			case !inOurs:
			case bytes.Equal(o, bf.Content):
				out.Changes = append(out.Changes, Change{Path: p, Delete: true})
			default:
				out.Kept = append(out.Kept, p)
			}
			continue
		}
		if !inOurs {
			if !inBase {
				out.Changes = append(out.Changes, Change{Path: p, Content: tf.Content, Mode: tf.Mode})
			}
			continue
		}
		if bytes.Equal(o, tf.Content) {
			continue
		}
		var baseContent []byte
		if inBase {
			baseContent = bf.Content
			if bytes.Equal(o, baseContent) {
				out.Changes = append(out.Changes, Change{Path: p, Content: tf.Content, Mode: tf.Mode})
				continue
			}
		}
		if binary(o) || binary(tf.Content) || binary(baseContent) {
			out.Kept = append(out.Kept, p)
			continue
		}
		merged, conflict := Merge3(baseContent, o, tf.Content, labels)
		if !bytes.Equal(merged, o) {
			out.Changes = append(out.Changes, Change{Path: p, Content: merged, Mode: tf.Mode, Conflict: conflict})
		}
	}
	return out
}

// Conflicts returns the paths whose new content carries conflict markers.
func (o Outcome) Conflicts() []string {
	var paths []string
	for _, c := range o.Changes {
		if c.Conflict {
			paths = append(paths, c.Path)
		}
	}
	return paths
}

func index(files []File) map[string]File {
	m := make(map[string]File, len(files))
	for _, f := range files {
		m[f.Path] = f
	}
	return m
}

func binary(content []byte) bool {
	return bytes.IndexByte(content, 0) >= 0
}
