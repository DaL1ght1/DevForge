package main

import (
	"context"
	"errors"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"devforge/provisioner/internal/artifacts"
	"devforge/provisioner/internal/backend"
	"devforge/provisioner/internal/config"
	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/git"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/httpapi"
	provKafka "devforge/provisioner/internal/kafka"
	"devforge/provisioner/internal/metrics"
	"devforge/provisioner/internal/tracing"
)

func main() {
	cfg, err := config.Load()
	if err != nil {
		log.Fatalf("[Config Error] %v", err)
	}

	if err := github.SetAPIURL(cfg.GithubAPIURL); err != nil {
		log.Fatalf("[Config Error] %v", err)
	}
	if cfg.GithubAPIURL != "" {
		log.Printf("[Provisioner] GitHub API at %s", cfg.GithubAPIURL)
	}
	gen := generator.NewProjectGenerator(cfg.TemplatesDir)
	factory := github.NewClientFactory(cfg.GithubAppID, cfg.GithubAppPrivateKey)
	deps := provKafka.Dependencies{
		Generator:       gen,
		Clients:         provKafka.InstallationClients(factory),
		TokenClient:     provKafka.UserTokenClients,
		Pusher:          git.NewPusher(),
		PerInstallation: cfg.PerInstallation,
		JobTimeout:      cfg.JobTimeout,
	}
	if cfg.InternalAPIToken != "" {
		backendClient := backend.NewClient(cfg.BackendInternalURL, cfg.InternalAPIToken)
		deps.UserTokens = backendClient
		deps.Jobs = backendClient
		gen.WithArtifacts(artifacts.NewStore(backendClient.TemplateArtifact, cfg.ArtifactCacheSize))
		log.Printf("[Provisioner] Templates, job claims and user tokens via %s", cfg.BackendInternalURL)
	} else {
		if info, err := os.Stat(cfg.TemplatesDir); err != nil || !info.IsDir() {
			log.Fatalf("[Config Error] INTERNAL_API_TOKEN is required to fetch templates from the backend (no local templates at %s)", cfg.TemplatesDir)
		}
		log.Printf("[Provisioner] INTERNAL_API_TOKEN not set: rendering templates from %s without job claims", cfg.TemplatesDir)
	}
	log.Printf("[Provisioner] %d consumers, %d concurrent jobs per installation, job timeout %s",
		cfg.Concurrency, cfg.PerInstallation, cfg.JobTimeout)

	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer cancel()
	metrics.Serve(ctx, cfg.MetricsAddr)
	shutdownTracing, err := tracing.Setup(ctx, "devforge-provisioner")
	if err != nil {
		log.Fatalf("[Tracing] %v", err)
	}
	defer func() {
		flush, cancelFlush := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancelFlush()
		_ = shutdownTracing(flush)
	}()

	worker := provKafka.NewProvisionWorker(provKafka.Options{
		Brokers:       cfg.KafkaBrokers,
		RequestTopic:  cfg.RequestTopic,
		ResponseTopic: cfg.ResponseTopic,
		ProgressTopic: cfg.ProgressTopic,
		GroupID:       cfg.KafkaGroupID,
		Concurrency:   cfg.Concurrency,
		Partitions:    cfg.Partitions,
	}, deps)
	workerDone := make(chan struct{})
	go func() {
		worker.Start(ctx)
		close(workerDone)
	}()

	server := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           httpapi.NewHandler(gen, cfg.InternalAPIToken, httpapi.WithTemplateFetcher(templateFetcher{factory}), httpapi.WithUpgradeRepositories(upgradeRepositories{factory})),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go func() {
		log.Printf("Provisioner listening on :%s (/health, /internal/render, /internal/validate, /internal/github/template, /internal/github/upgrade)", cfg.Port)
		if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Fatalf("HTTP server error: %v", err)
		}
	}()

	<-ctx.Done()
	log.Println("Shutting down provisioner...")
	_ = server.Shutdown(context.Background())
	<-workerDone
	worker.Close()
	log.Println("Provisioner stopped cleanly.")
}

type upgradeRepositories struct {
	factory *github.ClientFactory
}

func (u upgradeRepositories) ForInstallation(installationID int64) (httpapi.UpgradeRepository, error) {
	client, _, err := u.factory.ForInstallation(installationID)
	return client, err
}

type templateFetcher struct {
	factory *github.ClientFactory
}

func (f templateFetcher) FetchTemplate(ctx context.Context, installationID int64, owner, repo, ref, folder string) ([]byte, string, error) {
	client, _, err := f.factory.ForInstallation(installationID)
	if err != nil {
		return nil, "", err
	}
	return client.FetchTemplate(ctx, owner, repo, ref, folder, github.TemplateLimits{
		MaxFiles: generator.DefaultLimits.MaxFiles,
		MaxBytes: generator.DefaultLimits.MaxBytes,
	})
}
