package model

import "time"

const ContractVersion = 6
const MinContractVersion = 2

const (
	ActionProvision = "PROVISION"
	ActionArchive   = "ARCHIVE"
	ActionDelete    = "DELETE"
)

const (
	OwnerTypeUser         = "User"
	OwnerTypeOrganization = "Organization"
)

type ProvisionRequest struct {
	ContractVersion int                  `json:"contractVersion"`
	JobID           string               `json:"jobId"`
	ServiceID       string               `json:"serviceId"`
	ApplicationID   string               `json:"applicationId,omitempty"`
	ServiceName     string               `json:"serviceName"`
	TemplateName    string               `json:"templateName"`
	TemplateVersion string               `json:"templateVersion"`
	ArtifactDigest  string               `json:"artifactDigest,omitempty"`
	PackageName     string               `json:"packageName"`
	ClassName       string               `json:"className"`
	Description     string               `json:"description"`
	Variables       map[string]string    `json:"variables,omitempty"`
	Features        map[string][]string  `json:"features,omitempty"`
	Services        []ApplicationService `json:"services,omitempty"`
	InstallationID  int64                `json:"installationId"`
	OwnerLogin      string               `json:"ownerLogin"`
	OwnerType       string               `json:"ownerType"`
	Visibility      string               `json:"visibility"`
	Action          string               `json:"action,omitempty"`
	RepositoryID    int64                `json:"repositoryId,omitempty"`
	Extras          *RepositoryExtras    `json:"extras,omitempty"`
	RepositoryName  string               `json:"repositoryName,omitempty"`
}

// Repository is the name of the GitHub repository to create. It differs from the service name
// only in the hosted demo, where every visitor shares one organization.
func (r ProvisionRequest) Repository() string {
	if r.RepositoryName != "" {
		return r.RepositoryName
	}
	return r.ServiceName
}

// RepositoryExtras are repository settings chosen at creation that do not depend on the template.
type RepositoryExtras struct {
	DefaultBranch        string   `json:"defaultBranch,omitempty"`
	ProtectDefaultBranch bool     `json:"protectDefaultBranch,omitempty"`
	Topics               []string `json:"topics,omitempty"`
	License              string   `json:"license,omitempty"`
	LicenseHolder        string   `json:"licenseHolder,omitempty"`
	CodeOwners           []string `json:"codeOwners,omitempty"`
}

const DefaultBranch = "main"

// Branch is the branch the scaffold is pushed to.
func (r ProvisionRequest) Branch() string {
	if r.Extras != nil && r.Extras.DefaultBranch != "" {
		return r.Extras.DefaultBranch
	}
	return DefaultBranch
}

func (r ProvisionRequest) IsApplication() bool {
	return len(r.Services) > 0
}

func (r ProvisionRequest) IsTeardown() bool {
	return r.Action == ActionArchive || r.Action == ActionDelete
}

type ProvisionResponse struct {
	JobID         string   `json:"jobId,omitempty"`
	ServiceID     string   `json:"serviceId"`
	ApplicationID string   `json:"applicationId,omitempty"`
	ServiceName   string   `json:"serviceName"`
	OutputPath    string   `json:"outputPath,omitempty"`
	RepositoryURL string   `json:"repositoryUrl,omitempty"`
	RepositoryID  int64    `json:"repositoryId,omitempty"`
	Status        string   `json:"status"`
	ErrorMessage  string   `json:"errorMessage,omitempty"`
	Warnings      []string `json:"warnings,omitempty"`
}

const (
	StageRendering          = "RENDERING"
	StageCreatingRepository = "CREATING_REPOSITORY"
	StagePushing            = "PUSHING"
)

type ProgressEvent struct {
	JobID         string    `json:"jobId"`
	ServiceID     string    `json:"serviceId,omitempty"`
	ApplicationID string    `json:"applicationId,omitempty"`
	Stage         string    `json:"stage"`
	At            time.Time `json:"at"`
}

type GenerationRequest struct {
	ServiceName     string               `json:"serviceName"`
	TemplateName    string               `json:"templateName"`
	TemplateVersion string               `json:"templateVersion"`
	ArtifactDigest  string               `json:"artifactDigest,omitempty"`
	PackageName     string               `json:"packageName"`
	ClassName       string               `json:"className"`
	Description     string               `json:"description"`
	Variables       map[string]string    `json:"variables,omitempty"`
	Features        map[string][]string  `json:"features,omitempty"`
	Services        []ApplicationService `json:"services,omitempty"`
}

type ApplicationService struct {
	ServiceID       string              `json:"serviceId,omitempty"`
	ServiceName     string              `json:"serviceName"`
	TemplateName    string              `json:"templateName"`
	TemplateVersion string              `json:"templateVersion"`
	ArtifactDigest  string              `json:"artifactDigest,omitempty"`
	PackageName     string              `json:"packageName"`
	ClassName       string              `json:"className"`
	Description     string              `json:"description"`
	Variables       map[string]string   `json:"variables,omitempty"`
	Features        map[string][]string `json:"features,omitempty"`
	Port            int                 `json:"port"`
}

func (s ApplicationService) GenerationRequest() GenerationRequest {
	return GenerationRequest{
		ServiceName:     s.ServiceName,
		TemplateName:    s.TemplateName,
		TemplateVersion: s.TemplateVersion,
		ArtifactDigest:  s.ArtifactDigest,
		PackageName:     s.PackageName,
		ClassName:       s.ClassName,
		Description:     s.Description,
		Variables:       s.Variables,
		Features:        s.Features,
	}
}
