package kafka

import (
	"context"
	"errors"
	"fmt"
	"log"
	"net/http"
	"strings"
	"time"

	gh "github.com/google/go-github/v92/github"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/model"
)

const settingsTimeout = 20 * time.Second

// RepositorySettings is implemented by clients that can apply the optional creation extras.
type RepositorySettings interface {
	LicenseText(ctx context.Context, key string, year int, holder string) (string, error)
	SetDefaultBranch(ctx context.Context, owner, repo, branch string) error
	ReplaceTopics(ctx context.Context, owner, repo string, topics []string) error
	ProtectBranch(ctx context.Context, owner, repo, branch string, codeOwners bool) error
}

// addExtraFiles puts a LICENSE and a CODEOWNERS file in the first commit unless the template
// already ships them.
func (w *ProvisionWorker) addExtraFiles(ctx context.Context, client RepoClient, req model.ProvisionRequest, project *generator.Project) []string {
	extras := req.Extras
	if extras == nil {
		return nil
	}
	var warnings []string
	if len(extras.CodeOwners) > 0 && !hasFile(project, ".github/CODEOWNERS", "CODEOWNERS", "docs/CODEOWNERS") {
		owners := make([]string, len(extras.CodeOwners))
		for i, o := range extras.CodeOwners {
			owners[i] = "@" + o
		}
		project.Files = append(project.Files, generator.File{
			Path:    ".github/CODEOWNERS",
			Content: []byte("* " + strings.Join(owners, " ") + "\n"),
			Mode:    0o644,
			Origin:  "devforge",
		})
	}
	if extras.License != "" && !hasFile(project, "LICENSE", "LICENSE.md", "LICENSE.txt") {
		settings, ok := client.(RepositorySettings)
		if !ok {
			return append(warnings, "the license could not be added: this GitHub client cannot read licenses")
		}
		holder := extras.LicenseHolder
		if holder == "" {
			holder = req.OwnerLogin
		}
		lctx, cancel := context.WithTimeout(ctx, settingsTimeout)
		text, err := settings.LicenseText(lctx, extras.License, time.Now().Year(), holder)
		cancel()
		if err != nil {
			log.Printf("[Kafka Worker] License %s for %s: %v", extras.License, req.ServiceName, err)
			return append(warnings, fmt.Sprintf("the %s license could not be added: %s", extras.License, reason(err)))
		}
		project.Files = append(project.Files, generator.File{Path: "LICENSE", Content: []byte(text), Mode: 0o644, Origin: "devforge"})
	}
	return warnings
}

// applySettings runs after the push. A setting that fails becomes a warning: the repository
// and its code are already in place.
func applySettings(ctx context.Context, client RepoClient, req model.ProvisionRequest) []string {
	extras := req.Extras
	if extras == nil {
		return nil
	}
	settings, ok := client.(RepositorySettings)
	if !ok {
		return nil
	}
	owner, repo, branch := req.OwnerLogin, req.Repository(), req.Branch()
	var warnings []string
	step := func(what string, call func(context.Context) error) {
		sctx, cancel := context.WithTimeout(ctx, settingsTimeout)
		defer cancel()
		if err := call(sctx); err != nil {
			log.Printf("[Kafka Worker] %s for %s/%s: %v", what, owner, repo, err)
			warnings = append(warnings, fmt.Sprintf("%s failed: %s", what, reason(err)))
		}
	}
	if branch != model.DefaultBranch {
		step("setting the default branch", func(c context.Context) error {
			return settings.SetDefaultBranch(c, owner, repo, branch)
		})
	}
	if len(extras.Topics) > 0 {
		step("adding topics", func(c context.Context) error {
			return settings.ReplaceTopics(c, owner, repo, extras.Topics)
		})
	}
	if extras.ProtectDefaultBranch {
		step("protecting "+branch, func(c context.Context) error {
			return settings.ProtectBranch(c, owner, repo, branch, len(extras.CodeOwners) > 0)
		})
	}
	return warnings
}

func hasFile(project *generator.Project, paths ...string) bool {
	for _, f := range project.Files {
		for _, p := range paths {
			if strings.EqualFold(f.Path, p) {
				return true
			}
		}
	}
	return false
}

func reason(err error) string {
	var ghErr *gh.ErrorResponse
	if errors.As(err, &ghErr) && ghErr.Response != nil {
		switch ghErr.Response.StatusCode {
		case http.StatusForbidden:
			if strings.Contains(strings.ToLower(ghErr.Message), "upgrade") {
				return "GitHub requires a paid plan for this on private repositories"
			}
			return "the DevForge app is not allowed to do this"
		case http.StatusNotFound:
			return "GitHub could not find it, or the plan does not include it"
		}
		if ghErr.Message != "" {
			return ghErr.Message
		}
	}
	if errors.Is(err, context.DeadlineExceeded) {
		return "GitHub did not answer in time"
	}
	return "GitHub returned an error"
}
