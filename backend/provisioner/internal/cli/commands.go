package cli

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"text/tabwriter"
	"time"

	"github.com/spf13/cobra"
	"golang.org/x/term"

	"devforge/provisioner/internal/generator"
)

const defaultURL = "http://localhost:8080/api/v1"

var pollEvery = 2 * time.Second

var uuidPattern = regexp.MustCompile(`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`)

type app struct {
	version string
	in      io.Reader
	out     io.Writer
	errOut  io.Writer
}

// NewRoot builds the devforge command tree.
func NewRoot(version string, in io.Reader, out, errOut io.Writer) *cobra.Command {
	a := &app{version: version, in: in, out: out, errOut: errOut}
	root := &cobra.Command{
		Use:           "devforge",
		Short:         "Create services from DevForge templates and publish templates from the terminal",
		Version:       version,
		SilenceUsage:  true,
		SilenceErrors: true,
	}
	root.SetIn(in)
	root.SetOut(out)
	root.SetErr(errOut)
	template := &cobra.Command{Use: "template", Short: "Work with templates"}
	template.AddCommand(a.templateList(), a.templatePush())
	root.AddCommand(a.login(), a.logout(), a.whoami(), a.list(), a.get(), a.create(), a.validate(), template)
	return root
}

func (a *app) client() (*Client, error) {
	cfg, err := LoadConfig()
	if err != nil {
		return nil, err
	}
	if err := cfg.ready(); err != nil {
		return nil, err
	}
	return NewClient(cfg, a.version), nil
}

func (a *app) login() *cobra.Command {
	var apiURL string
	var fromStdin bool
	cmd := &cobra.Command{
		Use:   "login",
		Short: "Save an access token from your DevForge profile page",
		Example: "  devforge login --url https://devforge.example.com/api/v1\n" +
			"  echo \"$DEVFORGE_TOKEN\" | devforge login --token-stdin",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			saved, _ := LoadConfig()
			if apiURL == "" {
				apiURL = saved.URL
			}
			if apiURL == "" {
				apiURL = defaultURL
			}
			token, err := a.readToken(fromStdin)
			if err != nil {
				return err
			}
			cfg := Config{URL: strings.TrimRight(apiURL, "/"), Token: token}
			c := NewClient(cfg, a.version)
			user, err := c.CurrentUser(cmd.Context())
			if err != nil {
				return err
			}
			ws, err := c.Workspace(cmd.Context())
			if err != nil {
				return err
			}
			path, err := SaveConfig(cfg)
			if err != nil {
				return err
			}
			_, _ = fmt.Fprintf(a.out, "Signed in as %s in %s. Saved to %s\n", user.Username, ws.Name, path)
			return nil
		},
	}
	cmd.Flags().StringVar(&apiURL, "url", "", "API address, ending in /api/v1 (default "+defaultURL+")")
	cmd.Flags().BoolVar(&fromStdin, "token-stdin", false, "read the token from standard input")
	return cmd
}

func (a *app) readToken(fromStdin bool) (string, error) {
	var token string
	if fromStdin {
		data, err := io.ReadAll(io.LimitReader(a.in, 4096))
		if err != nil {
			return "", err
		}
		token = string(data)
	} else if f, ok := a.in.(*os.File); ok && term.IsTerminal(int(f.Fd())) {
		_, _ = fmt.Fprint(a.errOut, "Paste your access token (input hidden): ")
		data, err := term.ReadPassword(int(f.Fd()))
		_, _ = fmt.Fprintln(a.errOut)
		if err != nil {
			return "", err
		}
		token = string(data)
	} else {
		line, err := bufio.NewReader(a.in).ReadString('\n')
		if err != nil && !errors.Is(err, io.EOF) {
			return "", err
		}
		token = line
	}
	token = strings.TrimSpace(token)
	if !strings.HasPrefix(token, tokenPrefix) {
		return "", errors.New("that is not a DevForge access token: tokens start with " + tokenPrefix)
	}
	return token, nil
}

func (a *app) logout() *cobra.Command {
	return &cobra.Command{
		Use:   "logout",
		Short: "Forget the saved token (revoke it on your profile page to disable it)",
		Args:  cobra.NoArgs,
		RunE: func(*cobra.Command, []string) error {
			if err := RemoveConfig(); err != nil {
				return err
			}
			_, _ = fmt.Fprintln(a.out, "Signed out.")
			return nil
		},
	}
}

func (a *app) whoami() *cobra.Command {
	return &cobra.Command{
		Use:   "whoami",
		Short: "Show who the token belongs to and its workspace",
		Args:  cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			c, err := a.client()
			if err != nil {
				return err
			}
			user, err := c.CurrentUser(cmd.Context())
			if err != nil {
				return err
			}
			ws, err := c.Workspace(cmd.Context())
			if err != nil {
				return err
			}
			_, _ = fmt.Fprintf(a.out, "%s <%s>\nWorkspace: %s (%s)\n", user.Username, user.Email, ws.Name, strings.ToLower(ws.Role))
			return nil
		},
	}
}

func (a *app) list() *cobra.Command {
	var asJSON bool
	var limit int
	cmd := &cobra.Command{
		Use:     "list",
		Aliases: []string{"ls"},
		Short:   "List services in the token's workspace, newest first",
		Args:    cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			c, err := a.client()
			if err != nil {
				return err
			}
			services, err := c.Services(cmd.Context(), limit)
			if err != nil {
				return err
			}
			if asJSON {
				return a.printJSON(services)
			}
			if len(services) == 0 {
				_, _ = fmt.Fprintln(a.out, "No services yet. Create one with `devforge new`.")
				return nil
			}
			tw := tabwriter.NewWriter(a.out, 0, 2, 2, ' ', 0)
			_, _ = fmt.Fprintln(tw, "NAME\tSTATUS\tVERSION\tREPOSITORY\tID")
			for _, s := range services {
				version := ""
				if s.TemplateVersion != nil {
					version = s.TemplateVersion.Version
				}
				_, _ = fmt.Fprintf(tw, "%s\t%s\t%s\t%s\t%s\n", s.Name, s.Status, version, s.RepositoryURL, s.ID)
			}
			return tw.Flush()
		},
	}
	cmd.Flags().BoolVar(&asJSON, "json", false, "print JSON")
	cmd.Flags().IntVar(&limit, "limit", 100, "most services to show")
	return cmd
}

func (a *app) get() *cobra.Command {
	var asJSON bool
	cmd := &cobra.Command{
		Use:   "get <service-id>",
		Short: "Show one service",
		Args:  cobra.ExactArgs(1),
		RunE: func(cmd *cobra.Command, args []string) error {
			c, err := a.client()
			if err != nil {
				return err
			}
			s, err := c.Service(cmd.Context(), args[0])
			if err != nil {
				return err
			}
			if asJSON {
				return a.printJSON(s)
			}
			a.printService(s)
			return nil
		},
	}
	cmd.Flags().BoolVar(&asJSON, "json", false, "print JSON")
	return cmd
}

func (a *app) create() *cobra.Command {
	var templateRef, version, description string
	var vars, features []string
	var dryRun, wait, asJSON bool
	var timeout time.Duration
	cmd := &cobra.Command{
		Use:   "new <name>",
		Short: "Create a service from a template and push it to GitHub",
		Example: "  devforge new orders --template \"Spring Boot · Maven\" --var BASE_PACKAGE=com.acme --feature database=postgresql --wait\n" +
			"  devforge new orders --template <template-id> --dry-run",
		Args: cobra.ExactArgs(1),
		RunE: func(cmd *cobra.Command, args []string) error {
			ctx := cmd.Context()
			variables, err := parseVars(vars)
			if err != nil {
				return err
			}
			selected, err := parseFeatures(features)
			if err != nil {
				return err
			}
			c, err := a.client()
			if err != nil {
				return err
			}
			tpl, v, err := resolveTemplate(ctx, c, templateRef, version)
			if err != nil {
				return err
			}
			ws, err := c.Workspace(ctx)
			if err != nil {
				return err
			}
			req := ServiceRequest{
				Name:              args[0],
				Description:       description,
				TemplateVersionID: v.ID,
				WorkspaceID:       ws.ID,
				Variables:         variables,
				Features:          selected,
			}
			if dryRun {
				p, err := c.PreviewService(ctx, req)
				if err != nil {
					return err
				}
				if asJSON {
					return a.printJSON(p)
				}
				_, _ = fmt.Fprintf(a.out, "%s %s would create %d files (%s):\n", p.TemplateName, p.TemplateVersion, p.FileCount, humanBytes(p.TotalBytes))
				for _, f := range p.Files {
					_, _ = fmt.Fprintf(a.out, "  %s\n", f.Path)
				}
				return nil
			}
			s, err := c.CreateService(ctx, req)
			if err != nil {
				return err
			}
			if !asJSON {
				_, _ = fmt.Fprintf(a.out, "Creating %s from %s %s in %s (id %s)\n", s.Name, tpl.Name, v.Version, ws.Name, s.ID)
			}
			if wait {
				s, err = a.waitFor(ctx, c, s, timeout, !asJSON)
				if err != nil {
					return err
				}
			}
			if asJSON {
				return a.printJSON(s)
			}
			if wait {
				a.printService(s)
				if s.Status == "FAILED" {
					return errors.New("the service could not be created")
				}
			} else {
				_, _ = fmt.Fprintf(a.out, "Follow it with `devforge get %s`\n", s.ID)
			}
			return nil
		},
	}
	f := cmd.Flags()
	f.StringVarP(&templateRef, "template", "t", "", "template name or id (see `devforge template list`)")
	f.StringVar(&version, "version", "", "template version (default: the active one)")
	f.StringVarP(&description, "description", "d", "", "service description")
	f.StringArrayVar(&vars, "var", nil, "template variable, KEY=VALUE (repeatable)")
	f.StringArrayVar(&features, "feature", nil, "feature choice, GROUP=OPTION[,OPTION] (repeatable)")
	f.BoolVar(&dryRun, "dry-run", false, "list the files that would be generated without creating anything")
	f.BoolVarP(&wait, "wait", "w", false, "wait until the repository is pushed or creation fails")
	f.DurationVar(&timeout, "timeout", 10*time.Minute, "with --wait, how long to wait")
	f.BoolVar(&asJSON, "json", false, "print JSON")
	_ = cmd.MarkFlagRequired("template")
	return cmd
}

func (a *app) waitFor(ctx context.Context, c *Client, s Service, timeout time.Duration, verbose bool) (Service, error) {
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	ticker := time.NewTicker(pollEvery)
	defer ticker.Stop()
	last := s.Status
	for s.Status == "CREATING" {
		select {
		case <-ctx.Done():
			return s, fmt.Errorf("still %s after %s: check again with `devforge get %s`", strings.ToLower(s.Status), timeout, s.ID)
		case <-ticker.C:
		}
		next, err := c.Service(ctx, s.ID)
		if err != nil {
			if ctx.Err() != nil {
				continue
			}
			return s, err
		}
		s = next
		if verbose && s.Status != last {
			_, _ = fmt.Fprintf(a.errOut, "  %s\n", strings.ToLower(s.Status))
			last = s.Status
		}
	}
	return s, nil
}

func (a *app) validate() *cobra.Command {
	var strict bool
	cmd := &cobra.Command{
		Use:   "validate [template-dir]",
		Short: "Check a template folder with the same rules DevForge applies",
		Args:  cobra.MaximumNArgs(1),
		RunE: func(_ *cobra.Command, args []string) error {
			dir := "."
			if len(args) == 1 {
				dir = args[0]
			}
			return a.runValidate(dir, strict)
		},
	}
	cmd.Flags().BoolVar(&strict, "strict", false, "treat warnings as errors")
	return cmd
}

func (a *app) runValidate(dir string, strict bool) error {
	abs, err := filepath.Abs(dir)
	if err != nil {
		return err
	}
	if _, err := os.Stat(filepath.Join(abs, "template.yaml")); err != nil {
		return fmt.Errorf("%s has no template.yaml", dir)
	}
	name := filepath.Base(abs)
	report := generator.Validate(os.DirFS(abs), name, generator.DefaultLimits)
	for _, issue := range report.Issues {
		_, _ = fmt.Fprintf(a.out, "%-7s %s: %s\n", issue.Severity, issue.Path, issue.Message)
	}
	if !report.Valid() || (strict && len(report.Issues) > 0) {
		return fmt.Errorf("%s is not valid (%d issues)", name, len(report.Issues))
	}
	_, _ = fmt.Fprintf(a.out, "%s is valid: %d files, %d profiles rendered\n", name, report.Files, report.Profiles)
	return nil
}

func (a *app) templateList() *cobra.Command {
	var asJSON bool
	cmd := &cobra.Command{
		Use:     "list",
		Aliases: []string{"ls"},
		Short:   "List templates you can use",
		Args:    cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			c, err := a.client()
			if err != nil {
				return err
			}
			templates, err := c.Templates(cmd.Context())
			if err != nil {
				return err
			}
			if asJSON {
				return a.printJSON(templates)
			}
			tw := tabwriter.NewWriter(a.out, 0, 2, 2, ' ', 0)
			_, _ = fmt.Fprintln(tw, "NAME\tLANGUAGE\tFRAMEWORK\tBUILD\tVISIBILITY\tID")
			for _, t := range templates {
				_, _ = fmt.Fprintf(tw, "%s\t%s\t%s\t%s\t%s\t%s\n", t.Name, t.Language, t.Framework, t.BuildTool, t.Visibility, t.ID)
			}
			return tw.Flush()
		},
	}
	cmd.Flags().BoolVar(&asJSON, "json", false, "print JSON")
	return cmd
}

func (a *app) templatePush() *cobra.Command {
	var skipValidate bool
	cmd := &cobra.Command{
		Use:   "push [template-dir]",
		Short: "Upload a template folder as a new version in the token's workspace",
		Args:  cobra.MaximumNArgs(1),
		RunE: func(cmd *cobra.Command, args []string) error {
			dir := "."
			if len(args) == 1 {
				dir = args[0]
			}
			if !skipValidate {
				if err := a.runValidate(dir, false); err != nil {
					return err
				}
			}
			abs, err := filepath.Abs(dir)
			if err != nil {
				return err
			}
			archive, files, err := ZipTemplate(abs, generator.DefaultLimits)
			if err != nil {
				return err
			}
			c, err := a.client()
			if err != nil {
				return err
			}
			ws, err := c.Workspace(cmd.Context())
			if err != nil {
				return err
			}
			res, err := c.UploadTemplate(cmd.Context(), ws.ID, filepath.Base(abs)+".zip", archive)
			if err != nil {
				return err
			}
			switch {
			case res.Unchanged:
				_, _ = fmt.Fprintf(a.out, "%s %s is already uploaded: nothing changed.\n", res.Template.Name, res.Version.Version)
			default:
				_, _ = fmt.Fprintf(a.out, "Uploaded %s %s to %s (%d files). Publish it from the template page when it is ready.\n", res.Template.Name, res.Version.Version, ws.Name, files)
			}
			for _, w := range res.Warnings {
				_, _ = fmt.Fprintf(a.out, "warning %s: %s\n", w.Path, w.Message)
			}
			return nil
		},
	}
	cmd.Flags().BoolVar(&skipValidate, "no-validate", false, "skip the local check before uploading")
	return cmd
}

func resolveTemplate(ctx context.Context, c *Client, ref, version string) (Template, Version, error) {
	templates, err := c.Templates(ctx)
	if err != nil {
		return Template{}, Version{}, err
	}
	var matches []Template
	for _, t := range templates {
		if (uuidPattern.MatchString(ref) && strings.EqualFold(t.ID, ref)) || strings.EqualFold(t.Name, ref) {
			matches = append(matches, t)
		}
	}
	switch len(matches) {
	case 0:
		return Template{}, Version{}, fmt.Errorf("no template called %q: see `devforge template list`", ref)
	case 1:
	default:
		return Template{}, Version{}, fmt.Errorf("%d templates are called %q: use the id from `devforge template list`", len(matches), ref)
	}
	versions, err := c.Versions(ctx, matches[0].ID)
	if err != nil {
		return Template{}, Version{}, err
	}
	i := slices.IndexFunc(versions, func(v Version) bool {
		if version != "" {
			return v.Version == version
		}
		return v.Active && v.Status == "PUBLISHED"
	})
	if i < 0 {
		if version != "" {
			return Template{}, Version{}, fmt.Errorf("%s has no version %s", matches[0].Name, version)
		}
		return Template{}, Version{}, fmt.Errorf("%s has no published version", matches[0].Name)
	}
	return matches[0], versions[i], nil
}

func parseVars(pairs []string) (map[string]string, error) {
	if len(pairs) == 0 {
		return nil, nil
	}
	out := make(map[string]string, len(pairs))
	for _, p := range pairs {
		key, value, ok := strings.Cut(p, "=")
		if !ok || strings.TrimSpace(key) == "" {
			return nil, fmt.Errorf("--var %q: use KEY=VALUE", p)
		}
		out[strings.TrimSpace(key)] = value
	}
	return out, nil
}

func parseFeatures(pairs []string) (map[string][]string, error) {
	if len(pairs) == 0 {
		return nil, nil
	}
	out := make(map[string][]string, len(pairs))
	for _, p := range pairs {
		group, options, ok := strings.Cut(p, "=")
		group = strings.TrimSpace(group)
		if !ok || group == "" {
			return nil, fmt.Errorf("--feature %q: use GROUP=OPTION[,OPTION]", p)
		}
		for _, o := range strings.Split(options, ",") {
			if o = strings.TrimSpace(o); o != "" && !slices.Contains(out[group], o) {
				out[group] = append(out[group], o)
			}
		}
		if out[group] == nil {
			out[group] = []string{}
		}
	}
	return out, nil
}

func (a *app) printService(s Service) {
	tw := tabwriter.NewWriter(a.out, 0, 2, 2, ' ', 0)
	row := func(k, v string) {
		if v != "" {
			_, _ = fmt.Fprintf(tw, "%s\t%s\n", k, v)
		}
	}
	row("Name", s.Name)
	row("Status", s.Status)
	if s.TemplateVersion != nil {
		row("Template version", s.TemplateVersion.Version)
	}
	row("Repository", s.RepositoryURL)
	row("Failure", s.FailureReason)
	row("ID", s.ID)
	_ = tw.Flush()
	for _, w := range s.RepositoryWarnings {
		_, _ = fmt.Fprintf(a.out, "warning: %s\n", w)
	}
}

func (a *app) printJSON(v any) error {
	enc := json.NewEncoder(a.out)
	enc.SetIndent("", "  ")
	return enc.Encode(v)
}

func humanBytes(n int64) string {
	switch {
	case n >= 1<<20:
		return fmt.Sprintf("%.1f MB", float64(n)/(1<<20))
	case n >= 1<<10:
		return fmt.Sprintf("%.1f KB", float64(n)/(1<<10))
	default:
		return fmt.Sprintf("%d B", n)
	}
}
