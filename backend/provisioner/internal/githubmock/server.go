// Package githubmock is an in-memory stand-in for the parts of GitHub the provisioner uses: the
// installation token exchange, repository REST calls and git pushes over smart HTTP. It exists for
// load tests, so it adds a configurable latency to REST calls and reports rate-limit headers.
package githubmock

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/go-git/go-git/v5/plumbing"
	"github.com/go-git/go-git/v5/plumbing/format/pktline"
	"github.com/go-git/go-git/v5/plumbing/protocol/packp"
	"github.com/go-git/go-git/v5/plumbing/storer"
	"github.com/go-git/go-git/v5/plumbing/transport"
	"github.com/go-git/go-git/v5/plumbing/transport/server"
	"github.com/go-git/go-git/v5/storage/memory"
)

const rateLimit = 5000

type repo struct {
	ID            int64
	Owner         string
	Name          string
	Private       bool
	DefaultBranch string
	Topics        []string
	storage       *memory.Storage
	pushes        int
}

// Server is an http.Handler faking GitHub.
type Server struct {
	baseURL string
	latency time.Duration

	mu     sync.Mutex
	repos  map[string]*repo
	byID   map[int64]*repo
	nextID int64

	requests atomic.Int64
	pushes   atomic.Int64
	git      transport.Transport
	mux      *http.ServeMux
}

// New returns a mock whose clone URLs start with baseURL and whose REST calls take latency.
func New(baseURL string, latency time.Duration) *Server {
	s := &Server{
		baseURL: strings.TrimRight(baseURL, "/"),
		latency: latency,
		repos:   map[string]*repo{},
		byID:    map[int64]*repo{},
		nextID:  1000,
		mux:     http.NewServeMux(),
	}
	s.git = server.NewServer(loader{s})
	s.routes()
	return s
}

// SetBaseURL changes the address used in clone and HTML URLs, for servers bound to a random port.
func (s *Server) SetBaseURL(baseURL string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.baseURL = strings.TrimRight(baseURL, "/")
}

func (s *Server) routes() {
	rest := func(pattern string, h http.HandlerFunc) {
		s.mux.HandleFunc(pattern, func(w http.ResponseWriter, r *http.Request) {
			n := s.requests.Add(1)
			if s.latency > 0 {
				select {
				case <-time.After(s.latency):
				case <-r.Context().Done():
					return
				}
			}
			w.Header().Set("X-RateLimit-Limit", strconv.Itoa(rateLimit))
			w.Header().Set("X-RateLimit-Remaining", strconv.FormatInt(max(0, rateLimit-n%rateLimit), 10))
			h(w, r)
		})
	}
	rest("POST /app/installations/{id}/access_tokens", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusCreated, map[string]any{
			"token":      "ghs_mock",
			"expires_at": time.Now().Add(time.Hour).UTC().Format(time.RFC3339),
		})
	})
	rest("POST /orgs/{owner}/repos", s.createRepo)
	rest("POST /user/repos", s.createRepo)
	rest("GET /repos/{owner}/{name}", s.withRepo(func(w http.ResponseWriter, _ *http.Request, rp *repo) {
		writeJSON(w, http.StatusOK, s.view(rp))
	}))
	rest("GET /repositories/{id}", func(w http.ResponseWriter, r *http.Request) {
		id, _ := strconv.ParseInt(r.PathValue("id"), 10, 64)
		s.mu.Lock()
		rp := s.byID[id]
		s.mu.Unlock()
		if rp == nil {
			notFound(w)
			return
		}
		writeJSON(w, http.StatusOK, s.view(rp))
	})
	rest("PATCH /repos/{owner}/{name}", s.withRepo(func(w http.ResponseWriter, r *http.Request, rp *repo) {
		var body struct {
			DefaultBranch *string `json:"default_branch"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		s.mu.Lock()
		if body.DefaultBranch != nil {
			rp.DefaultBranch = *body.DefaultBranch
		}
		s.mu.Unlock()
		writeJSON(w, http.StatusOK, s.view(rp))
	}))
	rest("PUT /repos/{owner}/{name}/topics", s.withRepo(func(w http.ResponseWriter, r *http.Request, rp *repo) {
		var body struct {
			Names []string `json:"names"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		s.mu.Lock()
		rp.Topics = body.Names
		s.mu.Unlock()
		writeJSON(w, http.StatusOK, map[string]any{"names": body.Names})
	}))
	rest("PUT /repos/{owner}/{name}/branches/{branch}/protection", s.withRepo(func(w http.ResponseWriter, _ *http.Request, _ *repo) {
		writeJSON(w, http.StatusOK, map[string]any{})
	}))
	rest("GET /licenses/{key}", func(w http.ResponseWriter, r *http.Request) {
		key := r.PathValue("key")
		writeJSON(w, http.StatusOK, map[string]any{
			"key": key, "name": strings.ToUpper(key),
			"body": strings.ToUpper(key) + " License\n\nCopyright (c) [year] [fullname]\n",
		})
	})
	rest("DELETE /repos/{owner}/{name}", func(w http.ResponseWriter, r *http.Request) {
		s.mu.Lock()
		defer s.mu.Unlock()
		key := r.PathValue("owner") + "/" + r.PathValue("name")
		if rp, ok := s.repos[key]; ok {
			delete(s.byID, rp.ID)
			delete(s.repos, key)
		}
		w.WriteHeader(http.StatusNoContent)
	})
	s.mux.HandleFunc("GET /{owner}/{repo}/info/refs", s.advertise)
	s.mux.HandleFunc("POST /{owner}/{repo}/git-receive-pack", s.receivePack)
	s.mux.HandleFunc("GET /_mock/stats", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusOK, s.Stats())
	})
}

func (s *Server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	s.mux.ServeHTTP(w, r)
}

// Stats counts what the mock has seen, for load-test reports.
type Stats struct {
	Repositories int   `json:"repositories"`
	Pushes       int64 `json:"pushes"`
	RESTRequests int64 `json:"restRequests"`
}

func (s *Server) Stats() Stats {
	s.mu.Lock()
	defer s.mu.Unlock()
	return Stats{Repositories: len(s.repos), Pushes: s.pushes.Load(), RESTRequests: s.requests.Load()}
}

// Files returns the paths in a repository's branch, for tests.
func (s *Server) Files(owner, name, branch string) ([]string, error) {
	s.mu.Lock()
	rp := s.repos[owner+"/"+name]
	s.mu.Unlock()
	if rp == nil {
		return nil, fmt.Errorf("no repository %s/%s", owner, name)
	}
	ref, err := rp.storage.Reference(plumbing.NewBranchReferenceName(branch))
	if err != nil {
		return nil, err
	}
	commit, err := objectCommit(rp.storage, ref.Hash())
	if err != nil {
		return nil, err
	}
	return commit, nil
}

func (s *Server) createRepo(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Name    string `json:"name"`
		Private bool   `json:"private"`
	}
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil || body.Name == "" {
		writeJSON(w, http.StatusUnprocessableEntity, map[string]any{"message": "Validation Failed"})
		return
	}
	owner := r.PathValue("owner")
	if owner == "" {
		owner = "mock-user"
	}
	s.mu.Lock()
	key := owner + "/" + body.Name
	if _, exists := s.repos[key]; exists {
		s.mu.Unlock()
		writeJSON(w, http.StatusUnprocessableEntity, map[string]any{
			"message": "Repository creation failed.",
			"errors":  []map[string]string{{"resource": "Repository", "field": "name", "message": "name already exists on this account"}},
		})
		return
	}
	s.nextID++
	rp := &repo{ID: s.nextID, Owner: owner, Name: body.Name, Private: body.Private, DefaultBranch: "main", storage: memory.NewStorage()}
	s.repos[key] = rp
	s.byID[rp.ID] = rp
	s.mu.Unlock()
	writeJSON(w, http.StatusCreated, s.view(rp))
}

func (s *Server) withRepo(h func(http.ResponseWriter, *http.Request, *repo)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		s.mu.Lock()
		rp := s.repos[r.PathValue("owner")+"/"+r.PathValue("name")]
		s.mu.Unlock()
		if rp == nil {
			notFound(w)
			return
		}
		h(w, r, rp)
	}
}

func (s *Server) view(rp *repo) map[string]any {
	s.mu.Lock()
	defer s.mu.Unlock()
	full := rp.Owner + "/" + rp.Name
	return map[string]any{
		"id":             rp.ID,
		"name":           rp.Name,
		"full_name":      full,
		"private":        rp.Private,
		"default_branch": rp.DefaultBranch,
		"topics":         rp.Topics,
		"html_url":       s.baseURL + "/" + full,
		"clone_url":      s.baseURL + "/" + full + ".git",
		"owner":          map[string]any{"login": rp.Owner},
	}
}

func (s *Server) endpoint(r *http.Request) (*transport.Endpoint, error) {
	return &transport.Endpoint{Protocol: "http", Path: "/" + r.PathValue("owner") + "/" + r.PathValue("repo")}, nil
}

func (s *Server) advertise(w http.ResponseWriter, r *http.Request) {
	if r.URL.Query().Get("service") != "git-receive-pack" {
		http.Error(w, "only pushes are supported", http.StatusForbidden)
		return
	}
	ep, err := s.endpoint(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	session, err := s.git.NewReceivePackSession(ep, nil)
	if err != nil {
		notFound(w)
		return
	}
	defer func() { _ = session.Close() }()
	refs, err := session.AdvertisedReferencesContext(r.Context())
	if err != nil {
		http.Error(w, err.Error(), http.StatusInternalServerError)
		return
	}
	refs.Prefix = [][]byte{[]byte("# service=git-receive-pack"), pktline.Flush}
	w.Header().Set("Content-Type", "application/x-git-receive-pack-advertisement")
	w.Header().Set("Cache-Control", "no-cache")
	_ = refs.Encode(w)
}

func (s *Server) receivePack(w http.ResponseWriter, r *http.Request) {
	ep, err := s.endpoint(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	session, err := s.git.NewReceivePackSession(ep, nil)
	if err != nil {
		notFound(w)
		return
	}
	defer func() { _ = session.Close() }()
	body, err := io.ReadAll(io.LimitReader(r.Body, 256<<20))
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	req := packp.NewReferenceUpdateRequest()
	if err := req.Decode(bytes.NewReader(body)); err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	status, err := session.ReceivePack(context.WithoutCancel(r.Context()), req)
	if status == nil {
		http.Error(w, fmt.Sprint(err), http.StatusInternalServerError)
		return
	}
	s.pushes.Add(1)
	w.Header().Set("Content-Type", "application/x-git-receive-pack-result")
	_ = status.Encode(w)
}

type loader struct{ s *Server }

func (l loader) Load(ep *transport.Endpoint) (storer.Storer, error) {
	path := strings.TrimSuffix(strings.Trim(ep.Path, "/"), ".git")
	l.s.mu.Lock()
	defer l.s.mu.Unlock()
	rp := l.s.repos[path]
	if rp == nil {
		return nil, transport.ErrRepositoryNotFound
	}
	rp.pushes++
	return rp.storage, nil
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func notFound(w http.ResponseWriter) {
	writeJSON(w, http.StatusNotFound, map[string]any{"message": "Not Found"})
}
