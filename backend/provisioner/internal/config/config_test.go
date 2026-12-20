package config

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestLoadRequiresGitHubCredentials(t *testing.T) {
	t.Setenv("GITHUB_APP_ID", "")
	t.Setenv("GITHUB_APP_INSTALLATION_ID", "")
	t.Setenv("GITHUB_APP_PRIVATE_KEY", "")
	t.Setenv("GITHUB_APP_PRIVATE_KEY_PATH", "")
	t.Setenv("GITHUB_OWNER", "")

	_, err := Load()
	if err == nil {
		t.Fatal("expected missing GitHub credentials to fail")
	}
	if err.Error() != "GITHUB_APP_ID environment variable is required" {
		t.Fatalf("unexpected error: %v", err)
	}
}

func TestLoadAppliesDefaultsAndNormalizesTopics(t *testing.T) {
	setGitHubAppEnvironment(t)
	t.Setenv("GITHUB_OWNER", "owner")
	t.Setenv("TEMPLATES_DIR", "")
	t.Setenv("PORT", "")
	t.Setenv("KAFKA_BOOTSTRAP_SERVERS", "broker-1:9092,broker-2:9092")
	t.Setenv("REQUEST_TOPIC", "requests")
	t.Setenv("RESPONSE_TOPIC", "responses")
	t.Setenv("GROUP_ID", "test-group")

	cfg, err := Load()
	if err != nil {
		t.Fatalf("Load failed: %v", err)
	}

	if cfg.Port != "8081" || cfg.TemplatesDir != "../templates" || cfg.Concurrency != 4 || cfg.PerInstallation != 2 || cfg.Partitions != 12 {
		t.Fatalf("unexpected defaults: %+v", cfg)
	}
	if cfg.RequestTopic != "requests-requestTopic" || cfg.ResponseTopic != "responses-responseTopic" {
		t.Fatalf("unexpected topics: %+v", cfg)
	}
	if len(cfg.KafkaBrokers) != 2 || cfg.KafkaBrokers[1] != "broker-2:9092" {
		t.Fatalf("unexpected brokers: %+v", cfg.KafkaBrokers)
	}
	if cfg.GithubAppID != 12345 || cfg.KafkaGroupID != "test-group" {
		t.Fatalf("unexpected GitHub App credentials/group: %+v", cfg)
	}
	if cfg.BackendInternalURL != "http://backend:8080/api/v1" || cfg.InternalAPIToken != "" {
		t.Fatalf("unexpected internal API defaults: %+v", cfg)
	}
}

func TestLoadDoesNotDuplicateTopicSuffixes(t *testing.T) {
	setGitHubAppEnvironment(t)
	t.Setenv("GITHUB_OWNER", "owner")
	t.Setenv("REQUEST_TOPIC", "requests-requestTopic")
	t.Setenv("RESPONSE_TOPIC", "responses-responseTopic")

	cfg, err := Load()
	if err != nil {
		t.Fatalf("Load failed: %v", err)
	}
	if cfg.RequestTopic != "requests-requestTopic" || cfg.ResponseTopic != "responses-responseTopic" {
		t.Fatalf("topic suffix was duplicated: %+v", cfg)
	}
	if cfg.ProgressTopic != "requests-progressTopic" {
		t.Fatalf("progress topic = %q, want requests-progressTopic", cfg.ProgressTopic)
	}
}

func TestLoadReadsEnvironmentFromNearestWorkingDirectory(t *testing.T) {
	root := t.TempDir()
	child := filepath.Join(root, "nested")
	if err := os.Mkdir(child, 0755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(
		filepath.Join(root, ".env"),
		[]byte("GITHUB_APP_ID=12345\nGITHUB_APP_INSTALLATION_ID=67890\nGITHUB_APP_PRIVATE_KEY=test-private-key\nGITHUB_OWNER=file-owner\nPORT=9090\n"),
		0600,
	); err != nil {
		t.Fatal(err)
	}
	t.Chdir(child)
	restoreEnv := func(key string) {
		value, present := os.LookupEnv(key)
		err := os.Unsetenv(key)
		if err != nil {
			t.Fatalf("Failed to unset env var %s: %v", key, err)
		}
		t.Cleanup(func() {
			if present {
				_ = os.Setenv(key, value)
			} else {
				_ = os.Unsetenv(key)
			}
		})
	}
	restoreEnv("GITHUB_APP_ID")
	restoreEnv("GITHUB_APP_INSTALLATION_ID")
	restoreEnv("GITHUB_APP_PRIVATE_KEY")
	restoreEnv("GITHUB_APP_PRIVATE_KEY_PATH")
	restoreEnv("GITHUB_OWNER")
	restoreEnv("PORT")

	cfg, err := Load()
	if err != nil {
		t.Fatalf("Load failed: %v", err)
	}
	if cfg.GithubAppID != 12345 || cfg.Port != "9090" {
		t.Fatalf("dotenv values were not loaded: %+v", cfg)
	}
}

func TestLoadNoLongerRequiresGlobalOwnerOrInstallation(t *testing.T) {
	setGitHubAppEnvironment(t)
	t.Setenv("GITHUB_APP_INSTALLATION_ID", "")
	t.Setenv("GITHUB_OWNER", "")
	t.Setenv("INTERNAL_API_TOKEN", "secret")

	cfg, err := Load()
	if err != nil {
		t.Fatalf("Load failed: %v", err)
	}
	if cfg.InternalAPIToken != "secret" {
		t.Fatalf("internal API token not loaded: %+v", cfg)
	}
}

func setGitHubAppEnvironment(t *testing.T) {
	t.Helper()
	t.Setenv("GITHUB_APP_ID", "12345")
	t.Setenv("GITHUB_APP_INSTALLATION_ID", "67890")
	t.Setenv("GITHUB_APP_PRIVATE_KEY", "test-private-key")
	t.Setenv("GITHUB_APP_PRIVATE_KEY_PATH", "")
	t.Setenv("INTERNAL_API_TOKEN", "")
	t.Setenv("BACKEND_INTERNAL_URL", "")
}

func TestLoadRejectsInvalidConcurrencySettings(t *testing.T) {
	for key, value := range map[string]string{
		"PROVISION_CONCURRENCY":      "0",
		"PROVISION_PER_INSTALLATION": "many",
		"PROVISION_JOB_TIMEOUT":      "-1s",
	} {
		t.Run(key, func(t *testing.T) {
			setGitHubAppEnvironment(t)
			t.Setenv(key, value)
			if _, err := Load(); err == nil || !strings.Contains(err.Error(), key) {
				t.Fatalf("expected %s error, got %v", key, err)
			}
		})
	}
}
