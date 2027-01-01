package cli

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"net/url"
	"strings"
	"time"
)

type Client struct {
	base  string
	token string
	http  *http.Client
	agent string
}

func NewClient(cfg Config, version string) *Client {
	return &Client{
		base:  cfg.URL,
		token: cfg.Token,
		http:  &http.Client{Timeout: 60 * time.Second},
		agent: "devforge-cli/" + version,
	}
}

type APIError struct {
	Status  int
	Message string
	Fields  map[string]string
}

func (e *APIError) Error() string {
	msg := e.Message
	if msg == "" {
		msg = http.StatusText(e.Status)
	}
	switch e.Status {
	case http.StatusUnauthorized:
		msg = "the token was rejected (revoked, expired or mistyped): run `devforge login` again"
	case http.StatusForbidden:
		msg += " (check the token's permissions)"
	}
	for field, problem := range e.Fields {
		msg += fmt.Sprintf("\n  %s: %s", field, problem)
	}
	return msg
}

func (c *Client) do(ctx context.Context, method, path string, body io.Reader, contentType string, out any) error {
	req, err := http.NewRequestWithContext(ctx, method, c.base+path, body)
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+c.token)
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", c.agent)
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	res, err := c.http.Do(req)
	if err != nil {
		return err
	}
	defer func() { _ = res.Body.Close() }()
	data, err := io.ReadAll(io.LimitReader(res.Body, 32<<20))
	if err != nil {
		return err
	}
	if res.StatusCode >= 300 {
		apiErr := &APIError{Status: res.StatusCode}
		var payload struct {
			Message          string            `json:"message"`
			ValidationErrors map[string]string `json:"validationErrors"`
		}
		if json.Unmarshal(data, &payload) == nil {
			apiErr.Message = payload.Message
			apiErr.Fields = payload.ValidationErrors
		}
		return apiErr
	}
	if out == nil || len(data) == 0 {
		return nil
	}
	return json.Unmarshal(data, out)
}

func (c *Client) getJSON(ctx context.Context, path string, out any) error {
	return c.do(ctx, http.MethodGet, path, nil, "", out)
}

func (c *Client) postJSON(ctx context.Context, path string, in, out any) error {
	data, err := json.Marshal(in)
	if err != nil {
		return err
	}
	return c.do(ctx, http.MethodPost, path, bytes.NewReader(data), "application/json", out)
}

type User struct {
	Username  string `json:"username"`
	Email     string `json:"email"`
	FirstName string `json:"firstName"`
	LastName  string `json:"lastName"`
}

type Workspace struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	Type string `json:"type"`
	Role string `json:"role"`
}

type Template struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Description string `json:"description"`
	Language    string `json:"language"`
	Framework   string `json:"framework"`
	BuildTool   string `json:"buildTool"`
	Visibility  string `json:"visibility"`
}

type Version struct {
	ID      string `json:"id"`
	Version string `json:"version"`
	Status  string `json:"status"`
	Active  bool   `json:"active"`
}

type Service struct {
	ID                 string     `json:"id"`
	Name               string     `json:"name"`
	Description        string     `json:"description"`
	Status             string     `json:"status"`
	RepositoryURL      string     `json:"repositoryUrl"`
	FailureReason      string     `json:"failureReason"`
	TemplateVersion    *Version   `json:"templateVersion"`
	Workspace          *Workspace `json:"workspace"`
	CreatedAt          time.Time  `json:"createdAt"`
	RepositoryWarnings []string   `json:"repositoryWarnings"`
}

type page[T any] struct {
	Content []T `json:"content"`
	Page    struct {
		Number     int `json:"number"`
		TotalPages int `json:"totalPages"`
	} `json:"page"`
}

type ServiceRequest struct {
	Name              string              `json:"name"`
	Description       string              `json:"description,omitempty"`
	TemplateVersionID string              `json:"templateVersionId"`
	WorkspaceID       string              `json:"workspaceId,omitempty"`
	Variables         map[string]string   `json:"variables,omitempty"`
	Features          map[string][]string `json:"features,omitempty"`
}

type PreviewFile struct {
	Path   string `json:"path"`
	Size   int    `json:"size"`
	Binary bool   `json:"binary"`
}

type Preview struct {
	TemplateName    string        `json:"templateName"`
	TemplateVersion string        `json:"templateVersion"`
	FileCount       int           `json:"fileCount"`
	TotalBytes      int64         `json:"totalBytes"`
	Files           []PreviewFile `json:"files"`
}

type UploadResult struct {
	Template        Template `json:"template"`
	Version         Version  `json:"version"`
	CreatedTemplate bool     `json:"createdTemplate"`
	Unchanged       bool     `json:"unchanged"`
	Warnings        []struct {
		Path    string `json:"path"`
		Message string `json:"message"`
	} `json:"warnings"`
}

func (c *Client) CurrentUser(ctx context.Context) (User, error) {
	var u User
	return u, c.postJSON(ctx, "/users/current", struct{}{}, &u)
}

// Workspace returns the workspace the token belongs to: the only one a token can see.
func (c *Client) Workspace(ctx context.Context) (Workspace, error) {
	var all []Workspace
	if err := c.getJSON(ctx, "/workspaces", &all); err != nil {
		return Workspace{}, err
	}
	if len(all) != 1 {
		return Workspace{}, fmt.Errorf("expected the token to see one workspace, got %d", len(all))
	}
	return all[0], nil
}

func (c *Client) Services(ctx context.Context, limit int) ([]Service, error) {
	return collect[Service](ctx, c, "/services", limit)
}

func (c *Client) Service(ctx context.Context, id string) (Service, error) {
	var s Service
	return s, c.getJSON(ctx, "/services/"+url.PathEscape(id), &s)
}

func (c *Client) Templates(ctx context.Context) ([]Template, error) {
	return collect[Template](ctx, c, "/templates", 500)
}

func (c *Client) Versions(ctx context.Context, templateID string) ([]Version, error) {
	var v []Version
	return v, c.getJSON(ctx, "/templates/"+url.PathEscape(templateID)+"/versions", &v)
}

func (c *Client) CreateService(ctx context.Context, req ServiceRequest) (Service, error) {
	var s Service
	return s, c.postJSON(ctx, "/services", req, &s)
}

func (c *Client) PreviewService(ctx context.Context, req ServiceRequest) (Preview, error) {
	var p Preview
	return p, c.postJSON(ctx, "/services/preview", req, &p)
}

func (c *Client) UploadTemplate(ctx context.Context, workspaceID, filename string, archive []byte) (UploadResult, error) {
	var body bytes.Buffer
	form := multipart.NewWriter(&body)
	part, err := form.CreateFormFile("file", filename)
	if err != nil {
		return UploadResult{}, err
	}
	if _, err := part.Write(archive); err != nil {
		return UploadResult{}, err
	}
	if err := form.Close(); err != nil {
		return UploadResult{}, err
	}
	var out UploadResult
	path := "/workspaces/" + url.PathEscape(workspaceID) + "/templates/upload"
	return out, c.do(ctx, http.MethodPost, path, &body, form.FormDataContentType(), &out)
}

func collect[T any](ctx context.Context, c *Client, path string, limit int) ([]T, error) {
	const size = 50
	var all []T
	for p := 0; len(all) < limit; p++ {
		sep := "?"
		if strings.Contains(path, "?") {
			sep = "&"
		}
		var batch page[T]
		if err := c.getJSON(ctx, fmt.Sprintf("%s%spage=%d&size=%d", path, sep, p, size), &batch); err != nil {
			return nil, err
		}
		all = append(all, batch.Content...)
		if batch.Page.Number+1 >= batch.Page.TotalPages || len(batch.Content) == 0 {
			break
		}
	}
	if len(all) > limit {
		all = all[:limit]
	}
	return all, nil
}
