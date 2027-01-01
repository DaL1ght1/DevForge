package config

import (
	"fmt"
	"log"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/joho/godotenv"
)

type Config struct {
	Port                string
	TemplatesDir        string
	GithubAppID         int64
	GithubAppPrivateKey []byte
	KafkaBrokers        []string
	RequestTopic        string
	ResponseTopic       string
	ProgressTopic       string
	KafkaGroupID        string
	BackendInternalURL  string
	InternalAPIToken    string
	MetricsAddr         string
	GithubAPIURL        string
	Concurrency         int
	PerInstallation     int
	Partitions          int
	JobTimeout          time.Duration
	ArtifactCacheSize   int
}

func loadDotEnv() (string, bool) {
	dir, err := os.Getwd()
	if err != nil {
		return "", false
	}
	for {
		candidate := filepath.Join(dir, ".env")
		if _, err := os.Stat(candidate); err == nil {
			if err := godotenv.Load(candidate); err != nil {
				log.Printf("[Config] Found %s but failed to load it: %v", candidate, err)
				return "", false
			}
			return candidate, true
		}
		parent := filepath.Dir(dir)
		if parent == dir {
			return "", false
		}
		dir = parent
	}
}
func loadGithubPrivateKey() ([]byte, error) {
	if path := os.Getenv("GITHUB_APP_PRIVATE_KEY_PATH"); path != "" {
		key, err := os.ReadFile(path)
		if err != nil {
			return nil, fmt.Errorf("reading GITHUB_APP_PRIVATE_KEY_PATH (%s): %w", path, err)
		}
		return key, nil
	}

	if inline := os.Getenv("GITHUB_APP_PRIVATE_KEY"); inline != "" {
		return []byte(strings.ReplaceAll(inline, `\n`, "\n")), nil
	}

	return nil, fmt.Errorf("GITHUB_APP_PRIVATE_KEY_PATH or GITHUB_APP_PRIVATE_KEY is required")
}

func requireInt64Env(key string) (int64, error) {
	raw := os.Getenv(key)
	if raw == "" {
		return 0, fmt.Errorf("%s environment variable is required", key)
	}
	val, err := strconv.ParseInt(raw, 10, 64)
	if err != nil {
		return 0, fmt.Errorf("%s must be a number, got %q", key, raw)
	}
	return val, nil
}

func Load() (*Config, error) {
	if path, ok := loadDotEnv(); ok {
		log.Printf("[Config] Successfully loaded environment from %s", path)
	} else {
		log.Println("[Config] No .env file found, falling back to system environment variables")
	}

	ghAppID, err := requireInt64Env("GITHUB_APP_ID")
	if err != nil {
		return nil, err
	}

	ghPrivateKey, err := loadGithubPrivateKey()
	if err != nil {
		return nil, err
	}

	for _, legacy := range []string{"GITHUB_APP_INSTALLATION_ID", "GITHUB_OWNER"} {
		if os.Getenv(legacy) != "" {
			log.Printf("[Config] %s is deprecated and ignored: each job names its own installation", legacy)
		}
	}

	templatesDir := getEnvOrDefault("TEMPLATES_DIR", "../templates")
	port := getEnvOrDefault("PORT", "8081")

	kafkaBootstrap := getEnvOrDefault("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092")
	brokers := strings.Split(kafkaBootstrap, ",")

	reqTopic := getEnvOrDefault("REQUEST_TOPIC", "provisioning")
	if !strings.HasSuffix(reqTopic, "-requestTopic") {
		reqTopic += "-requestTopic"
	}

	respTopic := getEnvOrDefault("RESPONSE_TOPIC", "provisioning")
	if !strings.HasSuffix(respTopic, "-responseTopic") {
		respTopic += "-responseTopic"
	}

	progressTopic := strings.TrimSuffix(reqTopic, "-requestTopic") + "-progressTopic"

	kafkaGroupID := getEnvOrDefault("GROUP_ID", "devforge-go-provisioner")

	concurrency, err := positiveIntEnv("PROVISION_CONCURRENCY", 4)
	if err != nil {
		return nil, err
	}
	perInstallation, err := positiveIntEnv("PROVISION_PER_INSTALLATION", 2)
	if err != nil {
		return nil, err
	}
	partitions, err := positiveIntEnv("KAFKA_PARTITIONS", 12)
	if err != nil {
		return nil, err
	}
	cacheSize, err := positiveIntEnv("TEMPLATE_ARTIFACT_CACHE", 64)
	if err != nil {
		return nil, err
	}
	jobTimeout, err := time.ParseDuration(getEnvOrDefault("PROVISION_JOB_TIMEOUT", "3m"))
	if err != nil || jobTimeout <= 0 {
		return nil, fmt.Errorf("PROVISION_JOB_TIMEOUT must be a positive duration such as 3m")
	}

	return &Config{
		Port:                port,
		TemplatesDir:        templatesDir,
		GithubAppID:         ghAppID,
		GithubAppPrivateKey: ghPrivateKey,
		KafkaBrokers:        brokers,
		RequestTopic:        reqTopic,
		ResponseTopic:       respTopic,
		ProgressTopic:       progressTopic,
		KafkaGroupID:        kafkaGroupID,
		BackendInternalURL:  getEnvOrDefault("BACKEND_INTERNAL_URL", "http://backend:8080/api/v1"),
		InternalAPIToken:    os.Getenv("INTERNAL_API_TOKEN"),
		MetricsAddr:         metricsAddr(),
		GithubAPIURL:        os.Getenv("GITHUB_API_URL"),
		Concurrency:         concurrency,
		PerInstallation:     perInstallation,
		Partitions:          partitions,
		JobTimeout:          jobTimeout,
		ArtifactCacheSize:   cacheSize,
	}, nil
}

func positiveIntEnv(key string, fallback int) (int, error) {
	raw := os.Getenv(key)
	if raw == "" {
		return fallback, nil
	}
	val, err := strconv.Atoi(raw)
	if err != nil || val < 1 {
		return 0, fmt.Errorf("%s must be a positive integer, got %q", key, raw)
	}
	return val, nil
}

func getEnvOrDefault(key, fallback string) string {
	if val := os.Getenv(key); val != "" {
		return val
	}
	return fallback
}

// metricsAddr is where Prometheus metrics are served: METRICS_ADDR, ":9091" by default, "off" to disable.
func metricsAddr() string {
	switch v := strings.TrimSpace(os.Getenv("METRICS_ADDR")); v {
	case "":
		return ":9091"
	case "off":
		return ""
	default:
		return v
	}
}
