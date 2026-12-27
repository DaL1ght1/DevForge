package generator

import (
	"errors"
	"fmt"
	"io/fs"
	"path"
	"regexp"
	"slices"
	"sort"
	"strings"
	"text/template"
	"text/template/parse"

	"go.yaml.in/yaml/v3"

	"devforge/provisioner/internal/model"
)

type Severity string

const (
	SeverityError   Severity = "error"
	SeverityWarning Severity = "warning"
)

type Issue struct {
	Severity Severity `json:"severity"`
	Path     string   `json:"path"`
	Message  string   `json:"message"`
}

type Limits struct {
	MaxFiles int
	MaxBytes int64
}

var DefaultLimits = Limits{MaxFiles: 2000, MaxBytes: 20 << 20}

type Report struct {
	Issues   []Issue `json:"issues"`
	Profiles int     `json:"profiles"`
	Files    int     `json:"files"`
	Bytes    int64   `json:"bytes"`
}

func (r Report) Valid() bool {
	return !slices.ContainsFunc(r.Issues, func(i Issue) bool { return i.Severity == SeverityError })
}

type fullManifest struct {
	SchemaVersion int    `yaml:"schemaVersion"`
	StableKey     string `yaml:"stableKey"`
	Name          string `yaml:"name"`
	Version       string `yaml:"version"`
	Language      string `yaml:"language"`
	Framework     string `yaml:"framework"`
	BuildTool     string `yaml:"buildTool"`
	Description   string `yaml:"description"`
	Logo          string `yaml:"logo"`
	Variables     []struct {
		Name    string   `yaml:"name"`
		Default string   `yaml:"default"`
		Options []string `yaml:"options"`
	} `yaml:"variables"`
	Features []struct {
		ID      string `yaml:"id"`
		Kind    string `yaml:"kind"`
		Options []struct {
			ID           string       `yaml:"id"`
			Requires     []string     `yaml:"requires"`
			Conflicts    []string     `yaml:"conflicts"`
			Dependencies []Dependency `yaml:"dependencies"`
		} `yaml:"options"`
	} `yaml:"features"`
	CI []struct {
		Name     string              `yaml:"name"`
		Features map[string][]string `yaml:"features"`
	} `yaml:"ci"`
}

var (
	variableName      = regexp.MustCompile(`^[A-Z][A-Z0-9_]{0,49}$`)
	logoKey           = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{0,29}$`)
	legacyPlaceholder = regexp.MustCompile(`\{\{([A-Z][A-Z0-9_]*)\}\}`)
	reservedVariables = []string{"SERVICE_NAME", "CLASS_NAME", "PACKAGE_NAME", "PACKAGE_PATH", "DESCRIPTION"}
)

// Validate runs the checks template sync relies on, plus a static pass over every template so a
// misspelled variable or feature id fails even in branches no CI profile renders.
func Validate(fsys fs.FS, folder string, limits Limits) Report {
	r := &reporter{}
	files, bytes := r.checkTree(fsys, limits)
	report := Report{Files: files, Bytes: bytes}
	m, ok := r.checkManifest(fsys, folder)
	if ok {
		declaredVars, ids := r.checkDeclarations(m)
		if m.SchemaVersion >= 2 {
			r.checkLayout(fsys, m)
			r.checkTemplates(fsys, m, declaredVars, ids)
		} else {
			r.checkLegacy(fsys, declaredVars)
		}
		if r.valid() {
			report.Profiles = r.renderProfiles(fsys, m)
		}
	}
	report.Issues = r.issues
	return report
}

type reporter struct{ issues []Issue }

func (r *reporter) errorf(p, format string, args ...any) {
	r.issues = append(r.issues, Issue{SeverityError, p, fmt.Sprintf(format, args...)})
}

func (r *reporter) warnf(p, format string, args ...any) {
	r.issues = append(r.issues, Issue{SeverityWarning, p, fmt.Sprintf(format, args...)})
}

func (r *reporter) valid() bool { return Report{Issues: r.issues}.Valid() }

func (r *reporter) checkTree(fsys fs.FS, limits Limits) (int, int64) {
	files := 0
	var total int64
	err := fs.WalkDir(fsys, ".", func(p string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if d.Type()&fs.ModeSymlink != 0 {
			r.errorf(p, "symbolic links are not allowed")
			return nil
		}
		if d.IsDir() {
			return nil
		}
		if !d.Type().IsRegular() {
			r.errorf(p, "only regular files are allowed")
			return nil
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		files++
		total += info.Size()
		return nil
	})
	if err != nil {
		r.errorf(".", "reading the template: %v", err)
	}
	if limits.MaxFiles > 0 && files > limits.MaxFiles {
		r.errorf(".", "%d files, the limit is %d", files, limits.MaxFiles)
	}
	if limits.MaxBytes > 0 && total > limits.MaxBytes {
		r.errorf(".", "%d bytes, the limit is %d", total, limits.MaxBytes)
	}
	return files, total
}

func (r *reporter) checkManifest(fsys fs.FS, folder string) (fullManifest, bool) {
	var m fullManifest
	data, err := fs.ReadFile(fsys, manifestFile)
	if errors.Is(err, fs.ErrNotExist) {
		r.errorf(manifestFile, "missing")
		return m, false
	}
	if err != nil {
		r.errorf(manifestFile, "%v", err)
		return m, false
	}
	if err := yaml.Unmarshal(data, &m); err != nil {
		r.errorf(manifestFile, "not valid YAML: %v", err)
		return m, false
	}
	if m.SchemaVersion == 0 {
		m.SchemaVersion = 1
	}
	if m.SchemaVersion != 1 && m.SchemaVersion != 2 {
		r.errorf(manifestFile, "schemaVersion must be 1 or 2")
	}
	required := map[string]string{
		"name": m.Name, "version": m.Version, "language": m.Language,
		"framework": m.Framework, "buildTool": m.BuildTool, "description": m.Description,
	}
	for _, field := range []string{"name", "version", "language", "framework", "buildTool", "description"} {
		if strings.TrimSpace(required[field]) == "" {
			r.errorf(manifestFile, "%s is required", field)
		}
	}
	if folder != "" && m.StableKey != "" && m.StableKey != folder {
		r.errorf(manifestFile, "stableKey %q must equal the folder name %q", m.StableKey, folder)
	}
	if len([]rune(m.Name)) > 20 {
		r.errorf(manifestFile, "name %q is longer than 20 characters", m.Name)
	}
	if len(m.Version) > 30 {
		r.errorf(manifestFile, "version is longer than 30 characters")
	}
	if len([]rune(m.Description)) > 300 {
		r.errorf(manifestFile, "description is longer than 300 characters")
	}
	if m.Logo != "" && !logoKey.MatchString(m.Logo) {
		r.errorf(manifestFile, "logo %q must be a lowercase key like spring or fastapi", m.Logo)
	}
	if m.SchemaVersion < 2 && len(m.Features) > 0 {
		r.errorf(manifestFile, "features require schemaVersion 2")
	}
	return m, true
}

func (r *reporter) checkDeclarations(m fullManifest) (map[string]bool, map[string]bool) {
	vars := map[string]bool{}
	for _, name := range reservedVariables {
		vars[name] = true
	}
	for _, v := range m.Variables {
		if !variableName.MatchString(v.Name) {
			r.errorf(manifestFile, "invalid variable name %q", v.Name)
		}
		if vars[v.Name] && !slices.Contains(reservedVariables, v.Name) {
			r.errorf(manifestFile, "duplicate variable %s", v.Name)
		}
		vars[v.Name] = true
		if v.Default != "" && len(v.Options) > 0 && !slices.Contains(v.Options, v.Default) {
			r.errorf(manifestFile, "default of %s is not one of its options", v.Name)
		}
	}
	ids := map[string]bool{}
	for _, g := range m.Features {
		if !featureID.MatchString(g.ID) {
			r.errorf(manifestFile, "invalid feature group id %q", g.ID)
		}
		if ids[g.ID] {
			r.errorf(manifestFile, "duplicate feature id %q", g.ID)
		}
		ids[g.ID] = true
		if g.Kind != "" && g.Kind != KindChoice && g.Kind != KindMulti {
			r.errorf(manifestFile, "feature group %s has unknown kind %q", g.ID, g.Kind)
		}
		if len(g.Options) == 0 {
			r.errorf(manifestFile, "feature group %s has no options", g.ID)
		}
		for _, o := range g.Options {
			if !featureID.MatchString(o.ID) {
				r.errorf(manifestFile, "invalid feature option id %q", o.ID)
			}
			if ids[o.ID] {
				r.errorf(manifestFile, "duplicate feature id %q", o.ID)
			}
			ids[o.ID] = true
		}
	}
	for _, g := range m.Features {
		for _, o := range g.Options {
			for _, ref := range append(slices.Clone(o.Requires), o.Conflicts...) {
				if !ids[ref] {
					r.errorf(manifestFile, "option %s refers to unknown feature %q", o.ID, ref)
				}
			}
		}
	}
	return vars, ids
}

func (r *reporter) checkLayout(fsys fs.FS, m fullManifest) {
	if info, err := fs.Stat(fsys, "base"); err != nil || !info.IsDir() {
		r.errorf("base", "schema v2 templates need a base/ folder")
	}
	entries, _ := fs.ReadDir(fsys, ".")
	for _, e := range entries {
		switch e.Name() {
		case manifestFile, "base", "features":
		default:
			r.warnf(e.Name(), "ignored: schema v2 templates only use template.yaml, base/ and features/")
		}
	}
	options := map[string]bool{}
	for _, g := range m.Features {
		for _, o := range g.Options {
			options[o.ID] = true
		}
	}
	overlays, _ := fs.ReadDir(fsys, "features")
	for _, e := range overlays {
		if !e.IsDir() || !options[e.Name()] {
			r.errorf(path.Join("features", e.Name()), "does not match any feature option id")
		}
	}
}

func (r *reporter) checkTemplates(fsys fs.FS, m fullManifest, declared map[string]bool, ids map[string]bool) {
	usedVars := map[string]bool{}
	usedIDs := map[string]bool{}
	funcs := templateFuncs(selection{})
	_ = fs.WalkDir(fsys, ".", func(p string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() || !strings.HasSuffix(p, templateSuffix) {
			return err
		}
		if !strings.HasPrefix(p, "base/") && !strings.HasPrefix(p, "features/") {
			return nil
		}
		content, err := fs.ReadFile(fsys, p)
		if err != nil {
			return err
		}
		tmpl, err := template.New(p).Delims("[[", "]]").Funcs(funcs).Parse(string(content))
		if err != nil {
			r.errorf(p, "%v", err)
			return nil
		}
		for _, t := range tmpl.Templates() {
			if t.Tree == nil || t.Root == nil {
				continue
			}
			inspect(t.Root, func(kind, name string) {
				switch kind {
				case "var":
					usedVars[name] = true
					if !declared[name] {
						r.errorf(p, "uses .Vars.%s, which template.yaml does not declare", name)
					}
				case "feature":
					usedIDs[name] = true
					if !ids[name] {
						r.errorf(p, "checks feature %q, which template.yaml does not declare", name)
					}
				}
			})
		}
		return nil
	})
	for _, v := range m.Variables {
		if !usedVars[v.Name] && !slices.Contains(reservedVariables, v.Name) {
			r.warnf(manifestFile, "variable %s is never used", v.Name)
		}
	}
	for _, g := range m.Features {
		for _, o := range g.Options {
			overlay, _ := fs.Stat(fsys, path.Join("features", o.ID))
			if !usedIDs[o.ID] && !usedIDs[g.ID] && overlay == nil && len(o.Dependencies) == 0 {
				r.warnf(manifestFile, "option %s has no overlay, no dependencies and is never checked", o.ID)
			}
		}
	}
}

// inspect reports every [[ .Vars.NAME ]] and every has/selected call with a literal argument.
func inspect(node parse.Node, report func(kind, name string)) {
	switch n := node.(type) {
	case *parse.ListNode:
		if n == nil {
			return
		}
		for _, c := range n.Nodes {
			inspect(c, report)
		}
	case *parse.ActionNode:
		inspect(n.Pipe, report)
	case *parse.IfNode:
		inspectBranch(&n.BranchNode, report)
	case *parse.RangeNode:
		inspectBranch(&n.BranchNode, report)
	case *parse.WithNode:
		inspectBranch(&n.BranchNode, report)
	case *parse.TemplateNode:
		inspect(n.Pipe, report)
	case *parse.PipeNode:
		if n == nil {
			return
		}
		for _, c := range n.Cmds {
			inspect(c, report)
		}
	case *parse.CommandNode:
		if len(n.Args) >= 2 {
			if ident, ok := n.Args[0].(*parse.IdentifierNode); ok && (ident.Ident == "has" || ident.Ident == "selected") {
				if s, ok := n.Args[1].(*parse.StringNode); ok {
					report("feature", s.Text)
				}
			}
		}
		for _, a := range n.Args {
			inspect(a, report)
		}
	case *parse.FieldNode:
		if len(n.Ident) >= 2 && n.Ident[0] == "Vars" {
			report("var", n.Ident[1])
		}
	case *parse.ChainNode:
		inspect(n.Node, report)
	}
}

func inspectBranch(b *parse.BranchNode, report func(kind, name string)) {
	inspect(b.Pipe, report)
	inspect(b.List, report)
	if b.ElseList != nil {
		inspect(b.ElseList, report)
	}
}

func (r *reporter) checkLegacy(fsys fs.FS, declared map[string]bool) {
	_ = fs.WalkDir(fsys, ".", func(p string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() || p == manifestFile {
			return err
		}
		content, err := fs.ReadFile(fsys, p)
		if err != nil {
			return err
		}
		seen := map[string]bool{}
		for _, match := range legacyPlaceholder.FindAllStringSubmatch(p+"\n"+string(content), -1) {
			name := match[1]
			if !declared[name] && !seen[name] {
				seen[name] = true
				r.errorf(p, "uses {{%s}}, which template.yaml does not declare", name)
			}
		}
		return nil
	})
}

func (r *reporter) renderProfiles(fsys fs.FS, m fullManifest) int {
	vars := map[string]string{}
	for _, v := range m.Variables {
		switch {
		case v.Default != "":
		case len(v.Options) > 0:
			vars[v.Name] = v.Options[0]
		default:
			vars[v.Name] = "sample"
		}
	}
	type profile struct {
		name     string
		features map[string][]string
	}
	profiles := []profile{{"no features", nil}}
	for _, p := range m.CI {
		profiles = append(profiles, profile{p.Name, p.Features})
	}
	sort.SliceStable(profiles[1:], func(i, j int) bool { return profiles[i+1].name < profiles[j+1].name })
	for _, p := range profiles {
		req := model.GenerationRequest{
			ServiceName:     "validate-service",
			TemplateVersion: "validate",
			PackageName:     "com.devforge.validateservice",
			ClassName:       "ValidateService",
			Description:     "Validation render",
			Variables:       vars,
			Features:        p.features,
		}
		if _, err := Render(fsys, req); err != nil {
			r.errorf("ci:"+p.name, "render failed: %v", err)
		}
	}
	return len(profiles)
}
