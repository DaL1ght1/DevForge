package github

import (
	"archive/tar"
	"bytes"
	"compress/gzip"
	"context"
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"net/http"
	"path"
	"strings"
	"unicode/utf8"

	"github.com/google/go-github/v92/github"

	"devforge/provisioner/internal/upgrade"
)

var ErrRepositoryTooLarge = errors.New("repository is too large to update automatically")

// Snapshot is a repository's default branch at one commit.
type Snapshot struct {
	Owner         string
	Name          string
	DefaultBranch string
	CommitSHA     string
	Files         map[string][]byte
}

// PullRequestSpec describes the branch, commit and pull request to open.
type PullRequestSpec struct {
	Branch        string
	Title         string
	Body          string
	CommitMessage string
	Changes       []upgrade.Change
}

type PullRequest struct {
	Number  int
	HTMLURL string
	Reused  bool
}

// ReadRepository downloads the default branch of the repository with that id. Links and
// other special entries are skipped: the update never touches them.
func (c *Client) ReadRepository(ctx context.Context, id int64, limits TemplateLimits) (*Snapshot, error) {
	repo, err := c.repositoryByID(ctx, id)
	if err != nil {
		return nil, err
	}
	owner, name, branch := repo.GetOwner().GetLogin(), repo.GetName(), repo.GetDefaultBranch()
	sha, err := retryIdempotent(ctx, c, func() (string, error) {
		s, _, err := c.ghClient.Repositories.GetCommitSHA1(ctx, owner, name, branch, "")
		return s, err
	})
	if err != nil {
		if isNotFound(err) {
			return nil, ErrRefNotFound
		}
		return nil, fmt.Errorf("resolve %s/%s@%s: %w", owner, name, branch, err)
	}
	body, err := c.downloadTarball(ctx, owner, name, sha)
	if err != nil {
		return nil, err
	}
	defer func() { _ = body.Close() }()
	files, err := readTarball(io.LimitReader(body, maxRepositoryArchiveBytes+1), limits)
	if err != nil {
		return nil, err
	}
	return &Snapshot{Owner: owner, Name: name, DefaultBranch: branch, CommitSHA: sha, Files: files}, nil
}

func readTarball(r io.Reader, limits TemplateLimits) (map[string][]byte, error) {
	gz, err := gzip.NewReader(r)
	if err != nil {
		return nil, fmt.Errorf("read archive: %w", err)
	}
	defer func() { _ = gz.Close() }()
	tr := tar.NewReader(gz)
	files := map[string][]byte{}
	total := int64(0)
	for {
		h, err := tr.Next()
		if errors.Is(err, io.EOF) {
			return files, nil
		}
		if err != nil {
			return nil, fmt.Errorf("read archive: %w", err)
		}
		if h.Typeflag != tar.TypeReg {
			continue
		}
		_, rel, ok := strings.Cut(h.Name, "/")
		if !ok || rel == "" || path.Clean(rel) != rel || strings.HasPrefix(rel, "../") {
			continue
		}
		total += h.Size
		if len(files) >= limits.MaxFiles || total > limits.MaxBytes {
			return nil, ErrRepositoryTooLarge
		}
		data, err := io.ReadAll(io.LimitReader(tr, h.Size))
		if err != nil {
			return nil, fmt.Errorf("read archive: %w", err)
		}
		files[rel] = data
	}
}

// OpenPullRequest commits the changes on top of the snapshot's commit to spec.Branch (moving
// the branch if it exists) and opens a pull request into the default branch, or reuses the
// open one for that branch.
func (c *Client) OpenPullRequest(ctx context.Context, snap *Snapshot, spec PullRequestSpec) (*PullRequest, error) {
	owner, repo := snap.Owner, snap.Name
	parent, err := retryIdempotent(ctx, c, func() (*github.Commit, error) {
		commit, _, err := c.ghClient.Git.GetCommit(ctx, owner, repo, snap.CommitSHA)
		return commit, err
	})
	if err != nil {
		return nil, fmt.Errorf("read commit %s: %w", snap.CommitSHA, err)
	}
	entries := make([]*github.TreeEntry, 0, len(spec.Changes))
	for _, change := range spec.Changes {
		entry, err := c.treeEntry(ctx, owner, repo, change)
		if err != nil {
			return nil, err
		}
		entries = append(entries, entry)
	}
	tree, err := retryRateLimited(ctx, c, func() (*github.Tree, error) {
		t, _, err := c.ghClient.Git.CreateTree(ctx, owner, repo, parent.GetTree().GetSHA(), entries)
		return t, err
	})
	if err != nil {
		return nil, fmt.Errorf("create tree: %w", err)
	}
	commit, err := retryRateLimited(ctx, c, func() (*github.Commit, error) {
		created, _, err := c.ghClient.Git.CreateCommit(ctx, owner, repo, github.Commit{
			Message: new(spec.CommitMessage),
			Tree:    &github.Tree{SHA: tree.SHA},
			Parents: []*github.Commit{{SHA: new(snap.CommitSHA)}},
		}, nil)
		return created, err
	})
	if err != nil {
		return nil, fmt.Errorf("create commit: %w", err)
	}
	if err := c.pointBranch(ctx, owner, repo, spec.Branch, commit.GetSHA()); err != nil {
		return nil, err
	}
	open, err := retryIdempotent(ctx, c, func() ([]*github.PullRequest, error) {
		prs, _, err := c.ghClient.PullRequests.List(ctx, owner, repo, &github.PullRequestListOptions{
			State: "open", Head: owner + ":" + spec.Branch,
		})
		return prs, err
	})
	if err != nil {
		return nil, fmt.Errorf("list pull requests: %w", err)
	}
	if len(open) > 0 {
		return &PullRequest{Number: open[0].GetNumber(), HTMLURL: open[0].GetHTMLURL(), Reused: true}, nil
	}
	pr, err := retryRateLimited(ctx, c, func() (*github.PullRequest, error) {
		created, _, err := c.ghClient.PullRequests.Create(ctx, owner, repo, github.CreatePullRequest{
			Title: new(spec.Title),
			Head:  spec.Branch,
			Base:  snap.DefaultBranch,
			Body:  new(spec.Body),
		})
		return created, err
	})
	if err != nil {
		return nil, fmt.Errorf("create pull request: %w", err)
	}
	return &PullRequest{Number: pr.GetNumber(), HTMLURL: pr.GetHTMLURL()}, nil
}

func (c *Client) treeEntry(ctx context.Context, owner, repo string, change upgrade.Change) (*github.TreeEntry, error) {
	entry := &github.TreeEntry{
		Path: new(change.Path),
		Mode: new(fileMode(change)),
		Type: new("blob"),
	}
	switch {
	case change.Delete:
	case len(change.Content) > 0 && utf8.Valid(change.Content) && bytes.IndexByte(change.Content, 0) < 0:
		entry.Content = new(string(change.Content))
	default:
		blob, err := retryRateLimited(ctx, c, func() (*github.Blob, error) {
			b, _, err := c.ghClient.Git.CreateBlob(ctx, owner, repo, github.Blob{
				Content:  new(base64.StdEncoding.EncodeToString(change.Content)),
				Encoding: new("base64"),
			})
			return b, err
		})
		if err != nil {
			return nil, fmt.Errorf("upload %s: %w", change.Path, err)
		}
		entry.SHA = blob.SHA
	}
	return entry, nil
}

func fileMode(change upgrade.Change) string {
	if change.Mode&0o111 != 0 {
		return "100755"
	}
	return "100644"
}

func (c *Client) pointBranch(ctx context.Context, owner, repo, branch, sha string) error {
	_, err := retryRateLimited(ctx, c, func() (*github.Reference, error) {
		ref, _, err := c.ghClient.Git.CreateRef(ctx, owner, repo, github.CreateRef{Ref: "refs/heads/" + branch, SHA: sha})
		return ref, err
	})
	var ghErr *github.ErrorResponse
	if errors.As(err, &ghErr) && ghErr.Response != nil && ghErr.Response.StatusCode == http.StatusUnprocessableEntity {
		_, err = retryRateLimited(ctx, c, func() (*github.Reference, error) {
			ref, _, err := c.ghClient.Git.UpdateRef(ctx, owner, repo, "heads/"+branch, github.UpdateRef{SHA: sha, Force: new(true)})
			return ref, err
		})
	}
	if err != nil {
		return fmt.Errorf("push branch %s: %w", branch, err)
	}
	return nil
}
