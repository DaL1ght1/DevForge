package github

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	gh "github.com/google/go-github/v92/github"

	"devforge/provisioner/internal/model"
)

func newTestClient(t *testing.T, handler http.Handler) *Client {
	t.Helper()
	srv := httptest.NewServer(handler)
	t.Cleanup(srv.Close)
	baseURL := srv.URL + "/"
	c, err := NewClient(http.DefaultTransport, gh.WithURLs(&baseURL, &baseURL))
	if err != nil {
		t.Fatalf("NewClient: %v", err)
	}
	return c
}

const createdAcmeRepo = `{"id":42,"owner":{"login":"acme"},"clone_url":"https://github.com/acme/svc.git","html_url":"https://github.com/acme/svc"}`

func TestCreateOrganizationRepositoryUsesOrgEndpoint(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orgs/acme/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(createdAcmeRepo))
	})
	repo, err := newTestClient(t, mux).CreateRepository(context.Background(), "acme", model.OwnerTypeOrganization, "svc", "desc", true)
	if err != nil {
		t.Fatalf("CreateRepository: %v", err)
	}
	if repo.ID != 42 || repo.CloneURL != "https://github.com/acme/svc.git" || repo.HTMLURL != "https://github.com/acme/svc" {
		t.Fatalf("unexpected repo: %+v", repo)
	}
}

func TestCreateUserRepositoryUsesAuthenticatedUserEndpoint(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /user/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(`{"id":7,"owner":{"login":"Alice"},"clone_url":"c","html_url":"h"}`))
	})
	repo, err := newTestClient(t, mux).CreateRepository(context.Background(), "alice", model.OwnerTypeUser, "svc", "", true)
	if err != nil {
		t.Fatalf("CreateRepository: %v", err)
	}
	if repo.ID != 7 {
		t.Fatalf("unexpected repo: %+v", repo)
	}
}

func TestRepositoryCreatedUnderUnexpectedOwnerIsRemoved(t *testing.T) {
	deleted := false
	mux := http.NewServeMux()
	mux.HandleFunc("POST /user/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(`{"id":9,"owner":{"login":"mallory"},"clone_url":"c","html_url":"h"}`))
	})
	mux.HandleFunc("GET /repos/mallory/svc", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":9}`))
	})
	mux.HandleFunc("DELETE /repos/mallory/svc", func(w http.ResponseWriter, _ *http.Request) {
		deleted = true
		w.WriteHeader(http.StatusNoContent)
	})
	_, err := newTestClient(t, mux).CreateRepository(context.Background(), "alice", model.OwnerTypeUser, "svc", "", true)
	if err == nil {
		t.Fatal("expected an owner mismatch error")
	}
	if !deleted {
		t.Fatal("expected the wrongly-owned repository to be removed")
	}
}

func TestInstallationForbiddenOnUserAccountIsNotPermitted(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /user/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusForbidden)
		_, _ = w.Write([]byte(`{"message":"Resource not accessible by integration"}`))
	})
	_, err := newTestClient(t, mux).CreateRepository(context.Background(), "alice", model.OwnerTypeUser, "svc", "", true)
	if !errors.Is(err, ErrNotPermitted) {
		t.Fatalf("expected ErrNotPermitted, got %v", err)
	}
}

func TestCreateRepositoryNameTakenDoesNotReuseExisting(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orgs/acme/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusUnprocessableEntity)
		_, _ = w.Write([]byte(`{"message":"Repository creation failed.","errors":[{"resource":"Repository","code":"custom","field":"name","message":"name already exists on this account"}]}`))
	})
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		t.Errorf("unexpected request after name conflict: %s %s", r.Method, r.URL.Path)
		w.WriteHeader(http.StatusInternalServerError)
	})
	_, err := newTestClient(t, mux).CreateRepository(context.Background(), "acme", model.OwnerTypeOrganization, "svc", "", true)
	if !errors.Is(err, ErrRepositoryExists) {
		t.Fatalf("expected ErrRepositoryExists, got %v", err)
	}
}

func TestCreateRepositoryServerErrorIsNotNameTaken(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orgs/acme/repos", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusBadGateway)
		_, _ = w.Write([]byte(`{"message":"bad gateway"}`))
	})
	_, err := newTestClient(t, mux).CreateRepository(context.Background(), "acme", model.OwnerTypeOrganization, "svc", "", true)
	if err == nil || errors.Is(err, ErrRepositoryExists) || errors.Is(err, ErrNotPermitted) {
		t.Fatalf("expected a plain error, got %v", err)
	}
}

func TestDeleteRepositorySkipsWhenIDDoesNotMatch(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repos/acme/svc", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":7}`))
	})
	mux.HandleFunc("DELETE /repos/acme/svc", func(w http.ResponseWriter, _ *http.Request) {
		t.Error("delete must not be called for a repository with a different id")
		w.WriteHeader(http.StatusNoContent)
	})
	if err := newTestClient(t, mux).DeleteRepository(context.Background(), "acme", "svc", 42); err == nil {
		t.Fatal("expected an error for mismatched repository id")
	}
}

func TestDeleteRepositoryDeletesWhenIDMatches(t *testing.T) {
	deleted := false
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repos/acme/svc", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":42}`))
	})
	mux.HandleFunc("DELETE /repos/acme/svc", func(w http.ResponseWriter, _ *http.Request) {
		deleted = true
		w.WriteHeader(http.StatusNoContent)
	})
	if err := newTestClient(t, mux).DeleteRepository(context.Background(), "acme", "svc", 42); err != nil {
		t.Fatalf("DeleteRepository: %v", err)
	}
	if !deleted {
		t.Fatal("expected repository to be deleted")
	}
}

func TestSecondaryRateLimitIsRetriedAfterRetryAfter(t *testing.T) {
	calls := 0
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orgs/acme/repos", func(w http.ResponseWriter, _ *http.Request) {
		calls++
		if calls == 1 {
			w.Header().Set("Retry-After", "1")
			w.WriteHeader(http.StatusForbidden)
			_, _ = w.Write([]byte(`{"message":"You have exceeded a secondary rate limit","documentation_url":"https://docs.github.com/rest/overview/rate-limits-for-the-rest-api#about-secondary-rate-limits"}`))
			return
		}
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(createdAcmeRepo))
	})
	c := newTestClient(t, mux)
	var waited []time.Duration
	c.sleep = func(_ context.Context, d time.Duration) error {
		waited = append(waited, d)
		return sleepContext(context.Background(), d)
	}

	repo, err := c.CreateRepository(context.Background(), "acme", model.OwnerTypeOrganization, "svc", "", true)
	if err != nil || repo.ID != 42 {
		t.Fatalf("CreateRepository = %+v, %v", repo, err)
	}
	if calls != 2 || len(waited) != 1 || waited[0] != time.Second {
		t.Fatalf("calls=%d waited=%v, want one 1s wait", calls, waited)
	}
}

func TestGetRepositoryReportsNotFound(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repos/acme/svc", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNotFound)
		_, _ = w.Write([]byte(`{"message":"Not Found"}`))
	})
	_, err := newTestClient(t, mux).GetRepository(context.Background(), "acme", "svc")
	if !errors.Is(err, ErrRepositoryNotFound) {
		t.Fatalf("expected ErrRepositoryNotFound, got %v", err)
	}
}

func TestArchiveRepositoryByIDUsesCurrentOwnerAndName(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":42,"name":"renamed","full_name":"acme/renamed","owner":{"login":"acme"}}`))
	})
	edited := false
	mux.HandleFunc("PATCH /repos/acme/renamed", func(w http.ResponseWriter, _ *http.Request) {
		edited = true
		_, _ = w.Write([]byte(`{"id":42,"archived":true}`))
	})
	if err := newTestClient(t, mux).ArchiveRepositoryByID(context.Background(), 42); err != nil {
		t.Fatalf("ArchiveRepositoryByID: %v", err)
	}
	if !edited {
		t.Fatal("expected the repository to be archived")
	}
}

func TestArchiveAlreadyArchivedRepositoryIsNoOp(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":42,"name":"svc","archived":true,"owner":{"login":"acme"}}`))
	})
	if err := newTestClient(t, mux).ArchiveRepositoryByID(context.Background(), 42); err != nil {
		t.Fatalf("ArchiveRepositoryByID: %v", err)
	}
}

func TestDeleteRepositoryByIDReportsMissingRepository(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNotFound)
		_, _ = w.Write([]byte(`{"message":"Not Found"}`))
	})
	err := newTestClient(t, mux).DeleteRepositoryByID(context.Background(), 42)
	if !errors.Is(err, ErrRepositoryNotFound) {
		t.Fatalf("expected ErrRepositoryNotFound, got %v", err)
	}
}

func TestDeleteRepositoryByIDForbiddenIsNotPermitted(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":42,"name":"svc","full_name":"alice/svc","owner":{"login":"alice"}}`))
	})
	mux.HandleFunc("DELETE /repos/alice/svc", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusForbidden)
		_, _ = w.Write([]byte(`{"message":"Must have admin rights"}`))
	})
	err := newTestClient(t, mux).DeleteRepositoryByID(context.Background(), 42)
	if !errors.Is(err, ErrNotPermitted) {
		t.Fatalf("expected ErrNotPermitted, got %v", err)
	}
}

func TestIdempotentCallIsRetriedOnServerError(t *testing.T) {
	calls := 0
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		calls++
		if calls < 3 {
			w.WriteHeader(http.StatusBadGateway)
			_, _ = w.Write([]byte(`{"message":"Bad Gateway"}`))
			return
		}
		_, _ = w.Write([]byte(`{"id":42,"name":"svc","archived":true,"owner":{"login":"acme"}}`))
	})
	c := newTestClient(t, mux)
	var waited []time.Duration
	c.sleep = func(context.Context, time.Duration) error {
		waited = append(waited, 0)
		return nil
	}

	if err := c.ArchiveRepositoryByID(context.Background(), 42); err != nil {
		t.Fatalf("ArchiveRepositoryByID: %v", err)
	}
	if calls != 3 || len(waited) != 2 {
		t.Fatalf("calls=%d waits=%d, want 3 calls and 2 waits", calls, len(waited))
	}
}

func TestIdempotentCallGivesUpAfterMaxRetries(t *testing.T) {
	calls := 0
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/42", func(w http.ResponseWriter, _ *http.Request) {
		calls++
		w.WriteHeader(http.StatusServiceUnavailable)
		_, _ = w.Write([]byte(`{"message":"unavailable"}`))
	})
	c := newTestClient(t, mux)
	c.sleep = func(context.Context, time.Duration) error { return nil }

	if err := c.DeleteRepositoryByID(context.Background(), 42); err == nil {
		t.Fatal("expected an error after retries")
	}
	if calls != maxTransientRetries+1 {
		t.Fatalf("calls=%d, want %d", calls, maxTransientRetries+1)
	}
}

func TestRepositoryCreationIsNotRetriedOnServerError(t *testing.T) {
	calls := 0
	mux := http.NewServeMux()
	mux.HandleFunc("POST /orgs/acme/repos", func(w http.ResponseWriter, _ *http.Request) {
		calls++
		w.WriteHeader(http.StatusBadGateway)
		_, _ = w.Write([]byte(`{"message":"Bad Gateway"}`))
	})
	c := newTestClient(t, mux)
	c.sleep = func(context.Context, time.Duration) error { return nil }

	if _, err := c.CreateRepository(context.Background(), "acme", model.OwnerTypeOrganization, "svc", "", true); err == nil {
		t.Fatal("expected an error")
	}
	if calls != 1 {
		t.Fatalf("create was called %d times; a retry could create the repository twice", calls)
	}
}

func TestBackoffGrowsAndStaysWithinJitterBounds(t *testing.T) {
	for attempt := range 3 {
		base := transientBaseWait << attempt
		for range 50 {
			d := backoff(attempt)
			if d < base/2 || d >= base/2+base {
				t.Fatalf("attempt %d: %v outside [%v, %v)", attempt, d, base/2, base/2+base)
			}
		}
	}
}
