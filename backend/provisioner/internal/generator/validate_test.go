package generator

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
	"testing/fstest"
)

const validManifest = `schemaVersion: 2
stableKey: "demo"
name: "Demo · Make"
version: "1.0.0"
language: "GO"
framework: "GIN"
buildTool: "GO_MODULES"
description: "Demo template"
logo: "demo"
variables:
  - name: GO_VERSION
    options: ["1.23", "1.24"]
    default: "1.24"
features:
  - id: database
    kind: choice
    options:
      - id: postgresql
      - id: mysql
        dependencies:
          - { artifact: mysql }
ci:
  - name: postgresql
    features: { database: [postgresql] }
`

func validTemplate() fstest.MapFS {
	return fstest.MapFS{
		"template.yaml":            {Data: []byte(validManifest)},
		"base/go.mod.tmpl":         {Data: []byte("go [[ .Vars.GO_VERSION ]]\n")},
		"base/db.go.tmpl":          {Data: []byte(`[[ if has "database" ]]db[[ end ]]`)},
		"features/postgresql/a.go": {Data: []byte("package a\n")},
	}
}

func messages(r Report, severity Severity) []string {
	var out []string
	for _, i := range r.Issues {
		if i.Severity == severity {
			out = append(out, i.Path+": "+i.Message)
		}
	}
	return out
}

func requireIssue(t *testing.T, r Report, severity Severity, fragment string) {
	t.Helper()
	for _, m := range messages(r, severity) {
		if strings.Contains(m, fragment) {
			return
		}
	}
	t.Fatalf("expected %s containing %q, got %v", severity, fragment, r.Issues)
}

func TestValidateAcceptsAWellFormedTemplate(t *testing.T) {
	r := Validate(validTemplate(), "demo", DefaultLimits)

	if len(r.Issues) != 0 {
		t.Fatalf("unexpected issues: %v", r.Issues)
	}
	if r.Profiles != 2 {
		t.Fatalf("rendered %d profiles, want 2", r.Profiles)
	}
}

func TestValidateFindsUndeclaredVariablesInBranchesNoProfileRenders(t *testing.T) {
	fsys := validTemplate()
	fsys["base/main.go.tmpl"] = &fstest.MapFile{Data: []byte(`[[ if has "mysql" ]][[ .Vars.JAVA_VERSION ]][[ end ]]`)}

	r := Validate(fsys, "demo", DefaultLimits)

	requireIssue(t, r, SeverityError, "base/main.go.tmpl: uses .Vars.JAVA_VERSION")
}

func TestValidateFindsMisspelledFeatureIds(t *testing.T) {
	fsys := validTemplate()
	fsys["base/x.tmpl"] = &fstest.MapFile{Data: []byte(`[[ if or (has "postgres") (has "mysql") ]]x[[ end ]]`)}

	r := Validate(fsys, "demo", DefaultLimits)

	requireIssue(t, r, SeverityError, `checks feature "postgres"`)
}

func TestValidateChecksManifestAndLayout(t *testing.T) {
	fsys := validTemplate()
	fsys["template.yaml"] = &fstest.MapFile{Data: []byte(strings.Replace(validManifest, `logo: "demo"`, `logo: "Demo Logo"`, 1))}
	fsys["features/redis/a.txt"] = &fstest.MapFile{Data: []byte("x")}

	r := Validate(fsys, "other-folder", DefaultLimits)

	requireIssue(t, r, SeverityError, "must equal the folder name")
	requireIssue(t, r, SeverityError, "logo")
	requireIssue(t, r, SeverityError, "features/redis: does not match")
	if r.Profiles != 0 {
		t.Fatal("an invalid template must not be rendered")
	}
}

func TestValidateRequiresManifestFields(t *testing.T) {
	r := Validate(fstest.MapFS{"template.yaml": {Data: []byte("schemaVersion: 2\nname: x\n")}}, "x", DefaultLimits)

	requireIssue(t, r, SeverityError, "version is required")
	requireIssue(t, r, SeverityError, "base/ folder")
}

func TestValidateEnforcesLimits(t *testing.T) {
	r := Validate(validTemplate(), "demo", Limits{MaxFiles: 2, MaxBytes: 10})

	requireIssue(t, r, SeverityError, "the limit is 2")
	requireIssue(t, r, SeverityError, "the limit is 10")
}

func TestValidateReportsRenderFailures(t *testing.T) {
	fsys := validTemplate()
	fsys["base/broken.tmpl"] = &fstest.MapFile{Data: []byte(`[[ .Unknown ]]`)}

	r := Validate(fsys, "demo", DefaultLimits)

	requireIssue(t, r, SeverityError, "ci:no features: render failed")
}

func TestValidateWarnsAboutUnusedDeclarations(t *testing.T) {
	fsys := validTemplate()
	fsys["base/go.mod.tmpl"] = &fstest.MapFile{Data: []byte("go 1.24\n")}
	delete(fsys, "base/db.go.tmpl")
	fsys["template.yaml"] = &fstest.MapFile{Data: []byte(validManifest + "  - name: lonely\n    features: {}\n")}
	fsys["template.yaml"].Data = []byte(strings.Replace(string(fsys["template.yaml"].Data),
		"      - id: mysql\n", "      - id: sqlite\n      - id: mysql\n", 1))

	r := Validate(fsys, "demo", DefaultLimits)

	if !r.Valid() {
		t.Fatalf("warnings must not fail validation: %v", r.Issues)
	}
	requireIssue(t, r, SeverityWarning, "variable GO_VERSION is never used")
	requireIssue(t, r, SeverityWarning, "option sqlite has no overlay")
}

func TestValidateChecksLegacyPlaceholders(t *testing.T) {
	fsys := fstest.MapFS{
		"template.yaml":       {Data: []byte("name: legacy\nversion: 1.0.0\nlanguage: GO\nframework: GIN\nbuildTool: GO_MODULES\ndescription: d\n")},
		"main.go.template":    {Data: []byte("package {{PACKAGE_NAME}} // {{UNKNOWN_VAR}}\n")},
		"{{SERVICE_NAME}}.md": {Data: []byte("x")},
	}

	r := Validate(fsys, "legacy", DefaultLimits)

	requireIssue(t, r, SeverityError, "{{UNKNOWN_VAR}}")
	if len(messages(r, SeverityError)) != 1 {
		t.Fatalf("only the undeclared placeholder should fail: %v", r.Issues)
	}
}

func TestEveryRepositoryTemplateValidates(t *testing.T) {
	root := filepath.Join("..", "..", "..", "templates")
	entries, err := os.ReadDir(root)
	if err != nil {
		t.Skipf("templates folder not found: %v", err)
	}
	for _, e := range entries {
		if !e.IsDir() {
			continue
		}
		t.Run(e.Name(), func(t *testing.T) {
			r := Validate(os.DirFS(filepath.Join(root, e.Name())), e.Name(), DefaultLimits)
			if len(r.Issues) != 0 {
				t.Fatalf("issues: %v", r.Issues)
			}
		})
	}
}
