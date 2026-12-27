package github

import (
	"archive/tar"
	"archive/zip"
	"bytes"
	"compress/gzip"
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"path"
	"strings"
	"time"

	"github.com/google/go-github/v92/github"
)

var (
	ErrRefNotFound      = errors.New("repository or ref not found, or not shared with the DevForge app")
	ErrTemplateNotFound = errors.New("no template.yaml in that folder")
	ErrTemplateTooLarge = errors.New("template folder is too large")
	ErrUnsafeTemplate   = errors.New("template folder contains a link or an unsafe path")
	ErrInvalidPath      = errors.New("folder must be a relative path inside the repository")
)

const maxRepositoryArchiveBytes = 200 << 20

type TemplateLimits struct {
	MaxFiles int
	MaxBytes int64
}

// FetchTemplate downloads the repository at ref and returns the folder as a zip with
// template.yaml at its root, plus the commit it came from.
func (c *Client) FetchTemplate(ctx context.Context, owner, repo, ref, folder string, limits TemplateLimits) ([]byte, string, error) {
	sub, err := cleanFolder(folder)
	if err != nil {
		return nil, "", err
	}
	if ref == "" {
		ref = "HEAD"
	}
	sha, err := retryIdempotent(ctx, c, func() (string, error) {
		s, _, err := c.ghClient.Repositories.GetCommitSHA1(ctx, owner, repo, ref, "")
		return s, err
	})
	if err != nil {
		if isNotFound(err) {
			return nil, "", ErrRefNotFound
		}
		return nil, "", fmt.Errorf("resolve %s/%s@%s: %w", owner, repo, ref, err)
	}
	body, err := c.downloadTarball(ctx, owner, repo, sha)
	if err != nil {
		return nil, "", err
	}
	defer func() { _ = body.Close() }()
	data, err := ExtractTemplate(io.LimitReader(body, maxRepositoryArchiveBytes+1), sub, limits)
	return data, sha, err
}

func (c *Client) downloadTarball(ctx context.Context, owner, repo, sha string) (io.ReadCloser, error) {
	link, err := retryIdempotent(ctx, c, func() (string, error) {
		u, _, err := c.ghClient.Repositories.GetArchiveLink(ctx, owner, repo, github.Tarball,
			&github.RepositoryContentGetOptions{Ref: sha}, 3)
		if err != nil {
			return "", err
		}
		return u.String(), nil
	})
	if err != nil {
		if isNotFound(err) {
			return nil, ErrRefNotFound
		}
		return nil, fmt.Errorf("archive link for %s/%s: %w", owner, repo, err)
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, link, nil)
	if err != nil {
		return nil, err
	}
	resp, err := (&http.Client{Timeout: 60 * time.Second}).Do(req)
	if err != nil {
		return nil, fmt.Errorf("download archive: %w", err)
	}
	if resp.StatusCode != http.StatusOK {
		_ = resp.Body.Close()
		return nil, fmt.Errorf("download archive: status %d", resp.StatusCode)
	}
	return resp.Body, nil
}

func isNotFound(err error) bool {
	var ghErr *github.ErrorResponse
	return errors.As(err, &ghErr) && ghErr.Response != nil &&
		(ghErr.Response.StatusCode == http.StatusNotFound || ghErr.Response.StatusCode == http.StatusUnprocessableEntity)
}

func cleanFolder(folder string) (string, error) {
	folder = strings.Trim(strings.ReplaceAll(folder, "\\", "/"), "/")
	if folder == "" || folder == "." {
		return "", nil
	}
	clean := path.Clean(folder)
	if clean == ".." || strings.HasPrefix(clean, "../") || strings.Contains(clean, ":") {
		return "", ErrInvalidPath
	}
	return clean, nil
}

// ExtractTemplate reads a GitHub tarball (one top-level "owner-repo-sha/" folder) and zips
// the files under sub. Sizes are counted while reading; links anywhere in sub are rejected.
func ExtractTemplate(r io.Reader, sub string, limits TemplateLimits) ([]byte, error) {
	counted := &countingReader{r: r}
	gz, err := gzip.NewReader(counted)
	if err != nil {
		return nil, fmt.Errorf("read archive: %w", err)
	}
	defer func() { _ = gz.Close() }()
	tr := tar.NewReader(gz)

	var out bytes.Buffer
	zw := zip.NewWriter(&out)
	files, total := 0, int64(0)
	manifest := false
	prefix := ""
	if sub != "" {
		prefix = sub + "/"
	}
	for {
		h, err := tr.Next()
		if errors.Is(err, io.EOF) {
			break
		}
		if err != nil {
			return nil, fmt.Errorf("read archive: %w", err)
		}
		if counted.n > maxRepositoryArchiveBytes {
			return nil, ErrTemplateTooLarge
		}
		if h.Typeflag == tar.TypeXGlobalHeader {
			continue
		}
		_, rest, ok := strings.Cut(h.Name, "/")
		if !ok || !strings.HasPrefix(rest, prefix) {
			continue
		}
		rel := strings.TrimPrefix(rest, prefix)
		if rel == "" {
			continue
		}
		switch h.Typeflag {
		case tar.TypeDir:
			continue
		case tar.TypeReg:
		default:
			return nil, ErrUnsafeTemplate
		}
		if path.Clean(rel) != strings.TrimSuffix(rel, "/") || strings.HasPrefix(rel, "../") {
			return nil, ErrUnsafeTemplate
		}
		files++
		if files > limits.MaxFiles {
			return nil, ErrTemplateTooLarge
		}
		total += h.Size
		if total > limits.MaxBytes {
			return nil, ErrTemplateTooLarge
		}
		if rel == "template.yaml" {
			manifest = true
		}
		w, err := zw.Create(rel)
		if err != nil {
			return nil, err
		}
		if _, err := io.Copy(w, io.LimitReader(tr, h.Size)); err != nil {
			return nil, fmt.Errorf("read archive: %w", err)
		}
	}
	if err := zw.Close(); err != nil {
		return nil, err
	}
	if !manifest {
		return nil, ErrTemplateNotFound
	}
	return out.Bytes(), nil
}

type countingReader struct {
	r io.Reader
	n int64
}

func (c *countingReader) Read(p []byte) (int, error) {
	n, err := c.r.Read(p)
	c.n += int64(n)
	return n, err
}
