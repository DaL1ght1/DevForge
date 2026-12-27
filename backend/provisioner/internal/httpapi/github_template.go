package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"regexp"
	"time"

	"devforge/provisioner/internal/github"
)

const fetchTimeout = 90 * time.Second

var (
	githubName = regexp.MustCompile(`^[A-Za-z0-9_.-]{1,100}$`)
	githubRef  = regexp.MustCompile(`^[A-Za-z0-9_./-]{0,250}$`)
)

// TemplateFetcher reads one template folder from a repository the installation can see.
type TemplateFetcher interface {
	FetchTemplate(ctx context.Context, installationID int64, owner, repo, ref, folder string) ([]byte, string, error)
}

type Option func(*options)

type options struct {
	fetcher  TemplateFetcher
	upgrades UpgradeRepositories
}

func WithTemplateFetcher(f TemplateFetcher) Option {
	return func(o *options) { o.fetcher = f }
}

type fetchRequest struct {
	InstallationID int64  `json:"installationId"`
	Owner          string `json:"owner"`
	Repo           string `json:"repo"`
	Ref            string `json:"ref"`
	Path           string `json:"path"`
}

func githubTemplateHandler(fetcher TemplateFetcher, internalToken string) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !authorized(r, internalToken) {
			writeJSON(w, http.StatusUnauthorized, errorResponse{"invalid internal token"})
			return
		}
		if fetcher == nil {
			writeJSON(w, http.StatusServiceUnavailable, errorResponse{"GitHub import is not configured"})
			return
		}
		var req fetchRequest
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxRequestBytes)).Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, errorResponse{"invalid request body"})
			return
		}
		if req.InstallationID <= 0 || !githubName.MatchString(req.Owner) || !githubName.MatchString(req.Repo) ||
			!githubRef.MatchString(req.Ref) || len(req.Path) > 300 {
			writeJSON(w, http.StatusBadRequest, errorResponse{"invalid repository, ref or folder"})
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), fetchTimeout)
		defer cancel()
		data, sha, err := fetcher.FetchTemplate(ctx, req.InstallationID, req.Owner, req.Repo, req.Ref, req.Path)
		if err != nil {
			status, message := fetchError(err)
			if status >= 500 {
				log.Printf("[GitHub template] %s/%s@%s: %v", req.Owner, req.Repo, req.Ref, err)
			}
			writeJSON(w, status, errorResponse{message})
			return
		}
		w.Header().Set("Content-Type", "application/zip")
		w.Header().Set("X-Commit-Sha", sha)
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(data)
	}
}

func fetchError(err error) (int, string) {
	switch {
	case errors.Is(err, github.ErrRefNotFound):
		return http.StatusNotFound, err.Error()
	case errors.Is(err, github.ErrTemplateNotFound),
		errors.Is(err, github.ErrTemplateTooLarge),
		errors.Is(err, github.ErrUnsafeTemplate),
		errors.Is(err, github.ErrInvalidPath):
		return http.StatusUnprocessableEntity, err.Error()
	case errors.Is(err, context.DeadlineExceeded):
		return http.StatusGatewayTimeout, "downloading the repository timed out"
	default:
		return http.StatusBadGateway, "could not download the repository from GitHub"
	}
}
