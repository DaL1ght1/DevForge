package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"regexp"
	"strings"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/model"
	"devforge/provisioner/internal/upgrade"
)

var version = regexp.MustCompile(`^[A-Za-z0-9_.+-]{1,50}$`)

// UpgradeRepository is what an update needs from one GitHub installation.
type UpgradeRepository interface {
	ReadRepository(ctx context.Context, id int64, limits github.TemplateLimits) (*github.Snapshot, error)
	OpenPullRequest(ctx context.Context, snap *github.Snapshot, spec github.PullRequestSpec) (*github.PullRequest, error)
}

type UpgradeRepositories interface {
	ForInstallation(installationID int64) (UpgradeRepository, error)
}

func WithUpgradeRepositories(r UpgradeRepositories) Option {
	return func(o *options) { o.upgrades = r }
}

type upgradeRequest struct {
	InstallationID int64                   `json:"installationId"`
	RepositoryID   int64                   `json:"repositoryId"`
	FromVersion    string                  `json:"fromVersion"`
	ToVersion      string                  `json:"toVersion"`
	From           model.GenerationRequest `json:"from"`
	To             model.GenerationRequest `json:"to"`
}

type upgradeResponse struct {
	UpToDate  bool     `json:"upToDate"`
	Number    int      `json:"number"`
	URL       string   `json:"url"`
	Reused    bool     `json:"reused"`
	Branch    string   `json:"branch"`
	Changed   int      `json:"changed"`
	Conflicts []string `json:"conflicts"`
	Kept      []string `json:"kept"`
}

type upgradeError struct {
	status  int
	message string
}

func (e *upgradeError) Error() string { return e.message }

func githubUpgradeHandler(renderer Renderer, repos UpgradeRepositories, internalToken string) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !authorized(r, internalToken) {
			writeJSON(w, http.StatusUnauthorized, errorResponse{"invalid internal token"})
			return
		}
		if repos == nil {
			writeJSON(w, http.StatusServiceUnavailable, errorResponse{"GitHub updates are not configured"})
			return
		}
		var req upgradeRequest
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxRequestBytes)).Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, errorResponse{"invalid request body"})
			return
		}
		if req.InstallationID <= 0 || req.RepositoryID <= 0 ||
			!version.MatchString(req.FromVersion) || !version.MatchString(req.ToVersion) {
			writeJSON(w, http.StatusBadRequest, errorResponse{"invalid installation, repository or versions"})
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), fetchTimeout)
		defer cancel()
		resp, err := openUpgrade(ctx, renderer, repos, req)
		if err != nil {
			var ue *upgradeError
			if !errors.As(err, &ue) {
				ue = classifyUpgrade(err)
			}
			if ue.status >= 500 {
				log.Printf("[Upgrade] repository %d to %s: %v", req.RepositoryID, req.ToVersion, err)
			}
			writeJSON(w, ue.status, errorResponse{ue.message})
			return
		}
		writeJSON(w, http.StatusOK, resp)
	}
}

func openUpgrade(ctx context.Context, renderer Renderer, repos UpgradeRepositories, req upgradeRequest) (*upgradeResponse, error) {
	type rendered struct {
		files []upgrade.File
		err   error
	}
	render := func(g model.GenerationRequest) <-chan rendered {
		ch := make(chan rendered, 1)
		go func() {
			project, err := renderer.Render(ctx, g)
			if err != nil {
				ch <- rendered{err: err}
				return
			}
			files := make([]upgrade.File, 0, len(project.Files))
			for _, f := range project.Files {
				files = append(files, upgrade.File{Path: f.Path, Content: f.Content, Mode: f.Mode})
			}
			ch <- rendered{files: files}
		}()
		return ch
	}
	fromCh, toCh := render(req.From), render(req.To)

	repo, err := repos.ForInstallation(req.InstallationID)
	if err != nil {
		return nil, err
	}
	snap, err := repo.ReadRepository(ctx, req.RepositoryID, github.TemplateLimits{
		MaxFiles: 5 * generator.DefaultLimits.MaxFiles,
		MaxBytes: 5 * generator.DefaultLimits.MaxBytes,
	})
	if err != nil {
		return nil, err
	}
	from, to := <-fromCh, <-toCh
	for _, r := range []rendered{from, to} {
		if r.err != nil {
			if errors.Is(r.err, context.DeadlineExceeded) {
				return nil, r.err
			}
			return nil, &upgradeError{http.StatusUnprocessableEntity, "rendering the template failed: " + r.err.Error()}
		}
	}

	labels := upgrade.Labels{Ours: "your repository", Theirs: req.To.TemplateName + " " + req.ToVersion}
	plan := upgrade.Plan(from.files, to.files, snap.Files, labels)
	resp := &upgradeResponse{Conflicts: plan.Conflicts(), Kept: plan.Kept, Changed: len(plan.Changes)}
	if resp.Conflicts == nil {
		resp.Conflicts = []string{}
	}
	if resp.Kept == nil {
		resp.Kept = []string{}
	}
	if len(plan.Changes) == 0 {
		resp.UpToDate = true
		return resp, nil
	}
	resp.Branch = "devforge/update-" + req.ToVersion
	pr, err := repo.OpenPullRequest(ctx, snap, github.PullRequestSpec{
		Branch:        resp.Branch,
		Title:         fmt.Sprintf("Update %s template to %s", req.To.TemplateName, req.ToVersion),
		Body:          pullRequestBody(req, plan),
		CommitMessage: fmt.Sprintf("chore: update %s template from %s to %s", req.To.TemplateName, req.FromVersion, req.ToVersion),
		Changes:       plan.Changes,
	})
	if err != nil {
		return nil, err
	}
	resp.Number, resp.URL, resp.Reused = pr.Number, pr.HTMLURL, pr.Reused
	return resp, nil
}

func pullRequestBody(req upgradeRequest, plan upgrade.Outcome) string {
	var b strings.Builder
	fmt.Fprintf(&b, "DevForge regenerated this repository with **%s %s** (it was created from %s) using the same options, "+
		"and merged the differences into your current code.\n\n", req.To.TemplateName, req.ToVersion, req.FromVersion)
	if conflicts := plan.Conflicts(); len(conflicts) > 0 {
		b.WriteString("### Resolve before merging\n\nThese files changed both here and in the template. " +
			"Look for `<<<<<<<` markers:\n\n")
		for _, p := range conflicts {
			fmt.Fprintf(&b, "- `%s`\n", p)
		}
		b.WriteString("\n")
	}
	b.WriteString("### Files\n\n")
	for _, c := range plan.Changes {
		verb := "updated"
		if c.Delete {
			verb = "removed"
		}
		fmt.Fprintf(&b, "- `%s` %s\n", c.Path, verb)
	}
	if len(plan.Kept) > 0 {
		b.WriteString("\n### Left as they are\n\nThe template changed these too, but your version could not be merged " +
			"automatically, so they were not touched:\n\n")
		for _, p := range plan.Kept {
			fmt.Fprintf(&b, "- `%s`\n", p)
		}
	}
	return b.String()
}

func classifyUpgrade(err error) *upgradeError {
	switch {
	case errors.Is(err, github.ErrRepositoryNotFound), errors.Is(err, github.ErrRefNotFound):
		return &upgradeError{http.StatusNotFound, "the repository no longer exists or is not shared with the DevForge app"}
	case errors.Is(err, github.ErrRepositoryTooLarge):
		return &upgradeError{http.StatusUnprocessableEntity, err.Error()}
	case errors.Is(err, context.DeadlineExceeded):
		return &upgradeError{http.StatusGatewayTimeout, "preparing the update timed out"}
	default:
		return &upgradeError{http.StatusBadGateway, "GitHub refused the update; check that the DevForge app can write contents and pull requests"}
	}
}
