package main

import (
	"fmt"
	"io"
	"os"
	"path/filepath"

	"devforge/provisioner/internal/generator"
)

func validateTemplates(templatesRoot, only string, strict bool, w io.Writer) (bool, error) {
	names := []string{only}
	if only == "" {
		entries, err := os.ReadDir(templatesRoot)
		if err != nil {
			return false, err
		}
		names = names[:0]
		for _, e := range entries {
			if e.IsDir() {
				names = append(names, e.Name())
			}
		}
	}
	ok := true
	for _, name := range names {
		report := generator.Validate(os.DirFS(filepath.Join(templatesRoot, name)), name, generator.DefaultLimits)
		failed := !report.Valid() || (strict && len(report.Issues) > 0)
		status := "ok  "
		if failed {
			status = "FAIL"
			ok = false
		}
		_, _ = fmt.Fprintf(w, "%s %s (%d files, %d profiles rendered)\n", status, name, report.Files, report.Profiles)
		for _, issue := range report.Issues {
			_, _ = fmt.Fprintf(w, "     %-7s %s: %s\n", issue.Severity, issue.Path, issue.Message)
		}
	}
	return ok, nil
}
