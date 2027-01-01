package github

import (
	"context"
	"errors"
	"fmt"
	"io"
	"math/rand/v2"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/google/go-github/v92/github"

	"devforge/provisioner/internal/metrics"
	"devforge/provisioner/internal/model"
)

var ErrRepositoryExists = errors.New("repository already exists")
var ErrNotPermitted = errors.New("not permitted to create repository for this owner")
var ErrRepositoryNotFound = errors.New("repository not found")

const (
	maxRateLimitRetries = 3
	maxRateLimitWait    = time.Minute
	defaultAbuseWait    = 30 * time.Second
	maxTransientRetries = 3
	transientBaseWait   = 500 * time.Millisecond
)

type Client struct {
	ghClient *github.Client
	sleep    func(ctx context.Context, d time.Duration) error
}

type Repository struct {
	ID       int64
	CloneURL string
	HTMLURL  string
}

var apiURL atomic.Pointer[string]

// SetAPIURL points every client at another GitHub API, such as the load-test mock. Empty keeps
// api.github.com.
func SetAPIURL(raw string) error {
	raw = strings.TrimRight(strings.TrimSpace(raw), "/")
	if raw == "" {
		apiURL.Store(nil)
		return nil
	}
	if u, err := url.Parse(raw); err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" {
		return fmt.Errorf("GITHUB_API_URL %q is not an http(s) URL", raw)
	}
	apiURL.Store(&raw)
	return nil
}

func currentAPIURL() string {
	if p := apiURL.Load(); p != nil {
		return *p
	}
	return ""
}

func NewClient(transport http.RoundTripper, opts ...github.ClientOptionsFunc) (*Client, error) {
	base := []github.ClientOptionsFunc{
		github.WithTransport(metrics.GithubTransport(transport)),
		github.WithTimeout(30 * time.Second),
	}
	if custom := currentAPIURL(); custom != "" {
		root := custom + "/"
		base = append(base, github.WithURLs(&root, &root))
	}
	opts = append(base, opts...)
	gh, err := github.NewClient(opts...)
	if err != nil {
		return nil, fmt.Errorf("failed to create github client: %w", err)
	}

	return &Client{ghClient: gh, sleep: sleepContext}, nil
}

func NewTokenClient(token string, opts ...github.ClientOptionsFunc) (*Client, error) {
	return NewClient(http.DefaultTransport, append([]github.ClientOptionsFunc{github.WithAuthToken(token)}, opts...)...)
}

func (c *Client) CreateRepository(ctx context.Context, owner, ownerType, name, description string, private bool) (*Repository, error) {
	repo := &github.Repository{
		Name:        new(name),
		Description: new(description),
		Private:     new(private),
		AutoInit:    new(false),
	}
	org := owner
	if ownerType == model.OwnerTypeUser {
		org = ""
	}
	created, err := retryRateLimited(ctx, c, func() (*github.Repository, error) {
		r, _, err := c.ghClient.Repositories.Create(ctx, org, repo)
		return r, err
	})
	if err != nil {
		if isNameTaken(err) {
			return nil, fmt.Errorf("github repo %q in %q: %w", name, owner, ErrRepositoryExists)
		}
		if isNotPermitted(err) {
			return nil, fmt.Errorf("github repo %q in %q: %w: %v", name, owner, ErrNotPermitted, err)
		}
		return nil, fmt.Errorf("failed to create github repo %q: %w", name, err)
	}

	result := toRepository(created)
	if actual := created.GetOwner().GetLogin(); !strings.EqualFold(actual, owner) {
		if delErr := c.DeleteRepository(ctx, actual, name, result.ID); delErr != nil {
			return nil, fmt.Errorf("repository was created under %q instead of %q and cleanup failed: %w", actual, owner, delErr)
		}
		return nil, fmt.Errorf("repository was created under %q instead of %q", actual, owner)
	}
	return result, nil
}
func (c *Client) GetRepository(ctx context.Context, owner, name string) (*Repository, error) {
	found, err := retryIdempotent(ctx, c, func() (*github.Repository, error) {
		r, _, err := c.ghClient.Repositories.Get(ctx, owner, name)
		return r, err
	})
	if err != nil {
		var ghErr *github.ErrorResponse
		if errors.As(err, &ghErr) && ghErr.Response != nil && ghErr.Response.StatusCode == http.StatusNotFound {
			return nil, fmt.Errorf("github repo %q in %q: %w", name, owner, ErrRepositoryNotFound)
		}
		return nil, fmt.Errorf("failed to look up github repo %q: %w", name, err)
	}
	return toRepository(found), nil
}

func toRepository(r *github.Repository) *Repository {
	return &Repository{ID: r.GetID(), CloneURL: r.GetCloneURL(), HTMLURL: r.GetHTMLURL()}
}

func retryRateLimited[T any](ctx context.Context, c *Client, call func() (T, error)) (T, error) {
	for attempt := 0; ; attempt++ {
		result, err := call()
		wait, limited := rateLimitWait(err)
		if !limited || attempt >= maxRateLimitRetries {
			return result, err
		}
		if sleepErr := c.sleep(ctx, wait); sleepErr != nil {
			return result, err
		}
	}
}

func retryIdempotent[T any](ctx context.Context, c *Client, call func() (T, error)) (T, error) {
	for attempt := 0; ; attempt++ {
		result, err := retryRateLimited(ctx, c, call)
		if !isTransient(err) || attempt >= maxTransientRetries || ctx.Err() != nil {
			return result, err
		}
		if sleepErr := c.sleep(ctx, backoff(attempt)); sleepErr != nil {
			return result, err
		}
	}
}

func backoff(attempt int) time.Duration {
	wait := transientBaseWait << attempt
	return wait/2 + time.Duration(rand.Int64N(int64(wait)))
}

func isTransient(err error) bool {
	if err == nil {
		return false
	}
	var ghErr *github.ErrorResponse
	if errors.As(err, &ghErr) {
		if ghErr.Response == nil {
			return false
		}
		switch ghErr.Response.StatusCode {
		case http.StatusInternalServerError, http.StatusBadGateway, http.StatusServiceUnavailable, http.StatusGatewayTimeout:
			return true
		}
		return false
	}
	var netErr net.Error
	return errors.As(err, &netErr) || errors.Is(err, io.ErrUnexpectedEOF) || errors.Is(err, syscall.ECONNRESET)
}

func rateLimitWait(err error) (time.Duration, bool) {
	var abuse *github.AbuseRateLimitError
	if errors.As(err, &abuse) {
		wait := defaultAbuseWait
		if abuse.RetryAfter != nil {
			wait = *abuse.RetryAfter
		}
		return min(wait, maxRateLimitWait), true
	}
	var limit *github.RateLimitError
	if errors.As(err, &limit) {
		wait := time.Until(limit.Rate.Reset.Time)
		if wait <= 0 {
			wait = time.Second
		}
		return min(wait, maxRateLimitWait), wait <= maxRateLimitWait
	}
	return 0, false
}

func sleepContext(ctx context.Context, d time.Duration) error {
	timer := time.NewTimer(d)
	defer timer.Stop()
	select {
	case <-timer.C:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (c *Client) DeleteRepository(ctx context.Context, owner, name string, expectedID int64) error {
	existing, _, err := c.ghClient.Repositories.Get(ctx, owner, name)
	if err != nil {
		return fmt.Errorf("failed to look up github repo %q before delete: %w", name, err)
	}
	if existing.GetID() != expectedID {
		return fmt.Errorf("refusing to delete github repo %q: id %d does not match created id %d",
			name, existing.GetID(), expectedID)
	}
	if _, err := c.ghClient.Repositories.Delete(ctx, owner, name); err != nil {
		return fmt.Errorf("failed to delete github repo %q: %w", name, err)
	}
	return nil
}

func (c *Client) ArchiveRepositoryByID(ctx context.Context, id int64) error {
	repo, err := c.repositoryByID(ctx, id)
	if err != nil {
		return err
	}
	if repo.GetArchived() {
		return nil
	}
	_, err = retryIdempotent(ctx, c, func() (*github.Repository, error) {
		r, _, err := c.ghClient.Repositories.Edit(ctx, repo.GetOwner().GetLogin(), repo.GetName(), &github.Repository{Archived: new(true)})
		return r, err
	})
	if err != nil {
		return teardownError("archive", repo.GetFullName(), err)
	}
	return nil
}

func (c *Client) DeleteRepositoryByID(ctx context.Context, id int64) error {
	repo, err := c.repositoryByID(ctx, id)
	if err != nil {
		return err
	}
	_, err = retryIdempotent(ctx, c, func() (*github.Response, error) {
		return c.ghClient.Repositories.Delete(ctx, repo.GetOwner().GetLogin(), repo.GetName())
	})
	if err != nil {
		return teardownError("delete", repo.GetFullName(), err)
	}
	return nil
}

func (c *Client) repositoryByID(ctx context.Context, id int64) (*github.Repository, error) {
	repo, err := retryIdempotent(ctx, c, func() (*github.Repository, error) {
		r, _, err := c.ghClient.Repositories.GetByID(ctx, id)
		return r, err
	})
	if err != nil {
		var ghErr *github.ErrorResponse
		if errors.As(err, &ghErr) && ghErr.Response != nil && ghErr.Response.StatusCode == http.StatusNotFound {
			return nil, fmt.Errorf("github repo %d: %w", id, ErrRepositoryNotFound)
		}
		return nil, fmt.Errorf("failed to look up github repo %d: %w", id, err)
	}
	return repo, nil
}

func teardownError(verb, fullName string, err error) error {
	if isNotPermitted(err) {
		return fmt.Errorf("cannot %s github repo %q: %w: %v", verb, fullName, ErrNotPermitted, err)
	}
	return fmt.Errorf("failed to %s github repo %q: %w", verb, fullName, err)
}

func isNameTaken(err error) bool {
	var ghErr *github.ErrorResponse
	if !errors.As(err, &ghErr) || ghErr.Response == nil || ghErr.Response.StatusCode != http.StatusUnprocessableEntity {
		return false
	}
	for _, e := range ghErr.Errors {
		if e.Field == "name" && strings.Contains(strings.ToLower(e.Message), "already exists") {
			return true
		}
	}
	return false
}

func isNotPermitted(err error) bool {
	var ghErr *github.ErrorResponse
	if !errors.As(err, &ghErr) || ghErr.Response == nil {
		return false
	}
	return ghErr.Response.StatusCode == http.StatusForbidden || ghErr.Response.StatusCode == http.StatusNotFound
}
