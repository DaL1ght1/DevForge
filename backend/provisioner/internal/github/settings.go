package github

import (
	"context"
	"fmt"
	"strconv"
	"strings"

	"github.com/google/go-github/v92/github"
)

// LicenseText returns the license body from GitHub's catalog with the year and holder filled in.
func (c *Client) LicenseText(ctx context.Context, key string, year int, holder string) (string, error) {
	license, err := retryIdempotent(ctx, c, func() (*github.License, error) {
		l, _, err := c.ghClient.Licenses.Get(ctx, key)
		return l, err
	})
	if err != nil {
		return "", fmt.Errorf("license %s: %w", key, err)
	}
	return strings.NewReplacer(
		"[year]", strconv.Itoa(year),
		"[yyyy]", strconv.Itoa(year),
		"[fullname]", holder,
		"[name of copyright owner]", holder,
	).Replace(license.GetBody()), nil
}

func (c *Client) SetDefaultBranch(ctx context.Context, owner, repo, branch string) error {
	_, err := retryRateLimited(ctx, c, func() (*github.Repository, error) {
		r, _, err := c.ghClient.Repositories.Edit(ctx, owner, repo, &github.Repository{DefaultBranch: new(branch)})
		return r, err
	})
	return err
}

func (c *Client) ReplaceTopics(ctx context.Context, owner, repo string, topics []string) error {
	_, err := retryRateLimited(ctx, c, func() ([]string, error) {
		t, _, err := c.ghClient.Repositories.ReplaceAllTopics(ctx, owner, repo, topics)
		return t, err
	})
	return err
}

// ProtectBranch requires one approving review before merging and blocks force pushes and
// deletion. Code owner reviews are required when the repository has a CODEOWNERS file.
func (c *Client) ProtectBranch(ctx context.Context, owner, repo, branch string, codeOwners bool) error {
	_, err := retryRateLimited(ctx, c, func() (*github.Protection, error) {
		p, _, err := c.ghClient.Repositories.UpdateBranchProtection(ctx, owner, repo, branch, &github.ProtectionRequest{
			RequiredPullRequestReviews: &github.PullRequestReviewsEnforcementRequest{
				RequiredApprovingReviewCount: 1,
				RequireCodeOwnerReviews:      codeOwners,
			},
			AllowForcePushes: new(false),
			AllowDeletions:   new(false),
		})
		return p, err
	})
	return err
}
