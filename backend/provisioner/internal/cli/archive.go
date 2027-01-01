package cli

import (
	"archive/zip"
	"bytes"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path"
	"path/filepath"
	"time"

	"devforge/provisioner/internal/generator"
)

var skipDirs = map[string]bool{".git": true, "node_modules": true, ".idea": true, ".vscode": true}

// ZipTemplate packs a template folder with its files under one top-level folder, in a stable order.
func ZipTemplate(dir string, limits generator.Limits) ([]byte, int, error) {
	root := filepath.Base(filepath.Clean(dir))
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	files := 0
	var total int64
	err := filepath.WalkDir(dir, func(p string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if d.IsDir() {
			if p != dir && skipDirs[d.Name()] {
				return filepath.SkipDir
			}
			return nil
		}
		if !d.Type().IsRegular() {
			return nil
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		files++
		total += info.Size()
		if files > limits.MaxFiles || total > limits.MaxBytes {
			return fmt.Errorf("template is larger than %d files or %d MB", limits.MaxFiles, limits.MaxBytes>>20)
		}
		rel, err := filepath.Rel(dir, p)
		if err != nil {
			return err
		}
		w, err := zw.CreateHeader(&zip.FileHeader{
			Name:     path.Join(root, filepath.ToSlash(rel)),
			Method:   zip.Deflate,
			Modified: time.Date(2000, 1, 1, 0, 0, 0, 0, time.UTC),
		})
		if err != nil {
			return err
		}
		f, err := os.Open(p)
		if err != nil {
			return err
		}
		_, err = io.Copy(w, f)
		_ = f.Close()
		return err
	})
	if err != nil {
		return nil, 0, err
	}
	if err := zw.Close(); err != nil {
		return nil, 0, err
	}
	return buf.Bytes(), files, nil
}
