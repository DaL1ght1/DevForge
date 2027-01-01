package httpapi

import (
	"archive/zip"
	"bytes"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"regexp"
	"slices"
	"time"
	"unicode/utf8"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/metrics"
	"devforge/provisioner/internal/model"
)

const (
	maxRequestBytes   = 1 << 20
	maxInlineFileSize = 256 << 10
	renderTimeout     = 10 * time.Second
	maxArchiveBytes   = 25 << 20
	validateTimeout   = 20 * time.Second
)

var folderName = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$`)

type Renderer interface {
	Render(ctx context.Context, req model.GenerationRequest) (*generator.Project, error)
}

type PreviewFile struct {
	Path    string `json:"path"`
	Origin  string `json:"origin"`
	Size    int    `json:"size"`
	Binary  bool   `json:"binary"`
	Content string `json:"content,omitempty"`
	Omitted bool   `json:"omitted"`
	Sha256  string `json:"sha256"`
}

type PreviewResponse struct {
	Files      []PreviewFile `json:"files"`
	TotalBytes int           `json:"totalBytes"`
}

type errorResponse struct {
	Message string `json:"message"`
}

func authorized(r *http.Request, internalToken string) bool {
	return internalToken != "" && subtle.ConstantTimeCompare([]byte(r.Header.Get("X-Internal-Token")), []byte(internalToken)) == 1
}

func NewHandler(renderer Renderer, internalToken string, opts ...Option) http.Handler {
	var o options
	for _, opt := range opts {
		opt(&o)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("POST /internal/github/template", githubTemplateHandler(o.fetcher, internalToken))
	mux.HandleFunc("POST /internal/github/upgrade", githubUpgradeHandler(renderer, o.upgrades, internalToken))
	mux.HandleFunc("POST /internal/validate", func(w http.ResponseWriter, r *http.Request) {
		if !authorized(r, internalToken) {
			writeJSON(w, http.StatusUnauthorized, errorResponse{"invalid internal token"})
			return
		}
		folder := r.URL.Query().Get("folder")
		if !folderName.MatchString(folder) {
			writeJSON(w, http.StatusBadRequest, errorResponse{"folder must be a template folder name"})
			return
		}
		data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxArchiveBytes))
		if err != nil {
			writeJSON(w, http.StatusRequestEntityTooLarge, errorResponse{"template archive is too large"})
			return
		}
		archive, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
		if err != nil {
			writeJSON(w, http.StatusBadRequest, errorResponse{"body is not a zip archive"})
			return
		}
		done := make(chan generator.Report, 1)
		go func() { done <- generator.Validate(archive, folder, generator.DefaultLimits) }()
		select {
		case report := <-done:
			writeJSON(w, http.StatusOK, report)
		case <-time.After(validateTimeout):
			log.Printf("[Validate] Validation of %s timed out", folder)
			writeJSON(w, http.StatusGatewayTimeout, errorResponse{"template validation timed out"})
		}
	})
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusOK, map[string]string{"status": "UP"})
	})
	mux.HandleFunc("POST /internal/render", func(w http.ResponseWriter, r *http.Request) {
		if !authorized(r, internalToken) {
			writeJSON(w, http.StatusUnauthorized, errorResponse{"invalid internal token"})
			return
		}
		var req model.GenerationRequest
		decoder := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxRequestBytes))
		if err := decoder.Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, errorResponse{"malformed render request"})
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), renderTimeout)
		defer cancel()
		renderStarted := time.Now()
		project, err := renderer.Render(ctx, req)
		metrics.RenderDuration.WithLabelValues("preview").Observe(time.Since(renderStarted).Seconds())
		if err != nil {
			status := http.StatusUnprocessableEntity
			if errors.Is(err, context.DeadlineExceeded) {
				status = http.StatusGatewayTimeout
			}
			log.Printf("[Preview] Render of %s failed: %v", req.TemplateName, err)
			writeJSON(w, status, errorResponse{err.Error()})
			return
		}
		writeJSON(w, http.StatusOK, toPreview(project))
	})
	return mux
}

func toPreview(project *generator.Project) PreviewResponse {
	resp := PreviewResponse{Files: make([]PreviewFile, 0, len(project.Files))}
	for _, f := range project.Files {
		file := PreviewFile{
			Path:   f.Path,
			Origin: f.Origin,
			Size:   len(f.Content),
			Binary: isBinary(f.Content),
			Sha256: fmt.Sprintf("%x", sha256.Sum256(f.Content)),
		}
		switch {
		case file.Binary:
		case file.Size > maxInlineFileSize:
			file.Omitted = true
		default:
			file.Content = string(f.Content)
		}
		resp.TotalBytes += file.Size
		resp.Files = append(resp.Files, file)
	}
	return resp
}

func isBinary(content []byte) bool {
	if slices.Contains(content, 0) {
		return true
	}
	return !utf8.Valid(content)
}

func writeJSON(w http.ResponseWriter, status int, body any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(body)
}
