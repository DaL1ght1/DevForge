package kafka

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"math/rand/v2"
	"sync"
	"time"

	"devforge/provisioner/internal/backend"
	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/git"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/metrics"
	"devforge/provisioner/internal/model"
	"devforge/provisioner/internal/tracing"

	kafka "github.com/segmentio/kafka-go"
	"go.opentelemetry.io/otel/attribute"
)

const (
	statusCompleted = "COMPLETED"
	statusFailed    = "FAILED"
	statusSkipped   = "SKIPPED"

	pushAttempts    = 3
	publishAttempts = 3
	dlqSuffix       = "-dlq"
	errorHeader     = "x-devforge-error"
)

type messageWriter interface {
	WriteMessages(ctx context.Context, msgs ...kafka.Message) error
}

type ProjectRenderer interface {
	Render(ctx context.Context, req model.GenerationRequest) (*generator.Project, error)
}

type RepoClient interface {
	CreateRepository(ctx context.Context, owner, ownerType, name, description string, private bool) (*github.Repository, error)
	GetRepository(ctx context.Context, owner, name string) (*github.Repository, error)
	DeleteRepository(ctx context.Context, owner, name string, expectedID int64) error
	ArchiveRepositoryByID(ctx context.Context, id int64) error
	DeleteRepositoryByID(ctx context.Context, id int64) error
}

type ClientFactory interface {
	ForInstallation(installationID int64) (RepoClient, git.TokenSource, error)
}

type UserTokenSource interface {
	UserToken(ctx context.Context, jobID string) (string, error)
}

type RepoPusher interface {
	PushProject(ctx context.Context, project *generator.Project, remoteURL string, tokens git.TokenSource, force bool, branch string) error
}

type JobTracker interface {
	ClaimJob(ctx context.Context, jobID string) (backend.JobClaim, error)
	RecordRepository(ctx context.Context, jobID string, repositoryID int64) error
}

type Dependencies struct {
	Generator       ProjectRenderer
	Clients         ClientFactory
	TokenClient     func(token string) (RepoClient, error)
	UserTokens      UserTokenSource
	Pusher          RepoPusher
	Jobs            JobTracker
	PerInstallation int
	JobTimeout      time.Duration
	ClaimBackoff    time.Duration
	RetryBackoff    time.Duration
}

type Options struct {
	Brokers       []string
	RequestTopic  string
	ResponseTopic string
	ProgressTopic string
	GroupID       string
	Concurrency   int
	Partitions    int
}

type ProvisionWorker struct {
	readers  []*kafka.Reader
	writer   messageWriter
	dlq      messageWriter
	progress messageWriter
	deps     Dependencies
	limiter  *installationLimiter
}

func InstallationClients(f *github.ClientFactory) ClientFactory {
	return installationClients{f}
}

type installationClients struct{ f *github.ClientFactory }

func (c installationClients) ForInstallation(id int64) (RepoClient, git.TokenSource, error) {
	client, tokens, err := c.f.ForInstallation(id)
	if err != nil {
		return nil, nil, err
	}
	return client, tokens, nil
}

func UserTokenClients(token string) (RepoClient, error) {
	client, err := github.NewTokenClient(token)
	if err != nil {
		return nil, err
	}
	return client, nil
}

func NewProvisionWorker(opts Options, deps Dependencies) *ProvisionWorker {
	topics := []string{opts.RequestTopic, opts.ResponseTopic, opts.RequestTopic + dlqSuffix}
	if opts.ProgressTopic != "" {
		topics = append(topics, opts.ProgressTopic)
	}
	ensureTopics(opts.Brokers, max(opts.Partitions, 1), topics...)

	readers := make([]*kafka.Reader, max(opts.Concurrency, 1))
	for i := range readers {
		readers[i] = kafka.NewReader(kafka.ReaderConfig{
			Brokers:                opts.Brokers,
			GroupID:                opts.GroupID,
			Topic:                  opts.RequestTopic,
			MinBytes:               1,
			MaxBytes:               10e6,
			MaxWait:                500 * time.Millisecond,
			StartOffset:            kafka.FirstOffset,
			WatchPartitionChanges:  true,
			PartitionWatchInterval: 5 * time.Second,
		})
	}
	writer := &kafka.Writer{
		Addr:         kafka.TCP(opts.Brokers...),
		Topic:        opts.ResponseTopic,
		Balancer:     &kafka.Hash{},
		RequiredAcks: kafka.RequireAll,
		BatchTimeout: 5 * time.Millisecond,
	}
	dlq := &kafka.Writer{
		Addr:         kafka.TCP(opts.Brokers...),
		Topic:        opts.RequestTopic + dlqSuffix,
		Balancer:     &kafka.Hash{},
		RequiredAcks: kafka.RequireAll,
		BatchTimeout: 5 * time.Millisecond,
	}
	w := newWorker(readers, writer, deps)
	metrics.SetConsumerLag(func() float64 {
		var lag int64
		for _, r := range readers {
			if l := r.Stats().Lag; l > 0 {
				lag += l
			}
		}
		return float64(lag)
	})
	w.dlq = dlq
	if opts.ProgressTopic != "" {
		w.progress = &kafka.Writer{
			Addr:         kafka.TCP(opts.Brokers...),
			Topic:        opts.ProgressTopic,
			Balancer:     &kafka.Hash{},
			Async:        true,
			BatchTimeout: 10 * time.Millisecond,
			RequiredAcks: kafka.RequireOne,
			Completion: func(_ []kafka.Message, err error) {
				if err != nil {
					log.Printf("[Kafka Worker] Progress event not delivered: %v", err)
				}
			},
		}
	}
	return w
}

func newWorker(readers []*kafka.Reader, writer messageWriter, deps Dependencies) *ProvisionWorker {
	if deps.ClaimBackoff <= 0 {
		deps.ClaimBackoff = time.Second
	}
	if deps.RetryBackoff <= 0 {
		deps.RetryBackoff = time.Second
	}
	return &ProvisionWorker{
		readers: readers,
		writer:  writer,
		deps:    deps,
		limiter: newInstallationLimiter(deps.PerInstallation),
	}
}

// ensureTopics creates missing topics with the given partition count and adds partitions to
// existing ones that have fewer, so that every consumer of the group can be given work. It never
// connects to a topic's partition first: that would make a broker with topic auto-creation
// create it with its default single partition.
func ensureTopics(brokers []string, partitions int, topics ...string) {
	if len(brokers) == 0 || len(topics) == 0 {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	client := &kafka.Client{Addr: kafka.TCP(brokers...), Timeout: 10 * time.Second}

	configs := make([]kafka.TopicConfig, 0, len(topics))
	for _, topic := range topics {
		configs = append(configs, kafka.TopicConfig{Topic: topic, NumPartitions: partitions, ReplicationFactor: 1})
	}
	created, err := client.CreateTopics(ctx, &kafka.CreateTopicsRequest{Topics: configs})
	if err != nil {
		log.Printf("[Kafka Worker] Topic creation failed: %v", err)
		return
	}
	var existing []string
	for _, topic := range topics {
		switch err := created.Errors[topic]; {
		case err == nil:
		case errors.Is(err, kafka.TopicAlreadyExists):
			existing = append(existing, topic)
		default:
			log.Printf("[Kafka Worker] Topic %s could not be created: %v", topic, err)
		}
	}
	if len(existing) == 0 {
		return
	}
	meta, err := client.Metadata(ctx, &kafka.MetadataRequest{Topics: existing})
	if err != nil {
		log.Printf("[Kafka Worker] Topic check failed: %v", err)
		return
	}
	var grow []kafka.TopicPartitionsConfig
	for _, topic := range meta.Topics {
		if topic.Error == nil && len(topic.Partitions) < partitions {
			log.Printf("[Kafka Worker] Topic %s has %d partitions, raising it to %d", topic.Name, len(topic.Partitions), partitions)
			grow = append(grow, kafka.TopicPartitionsConfig{Name: topic.Name, Count: int32(partitions)})
		}
	}
	if len(grow) == 0 {
		return
	}
	resp, err := client.CreatePartitions(ctx, &kafka.CreatePartitionsRequest{Topics: grow})
	if err != nil {
		log.Printf("[Kafka Worker] Adding partitions failed: %v", err)
		return
	}
	for name, err := range resp.Errors {
		if err != nil && !errors.Is(err, kafka.InvalidPartitionNumber) {
			log.Printf("[Kafka Worker] Adding partitions to %s failed: %v", name, err)
		}
	}
}

func (w *ProvisionWorker) Start(ctx context.Context) {
	log.Printf("[Kafka Worker] Subscribed to topic %s with %d consumers", w.readers[0].Config().Topic, len(w.readers))
	var wg sync.WaitGroup
	for i, reader := range w.readers {
		wg.Add(1)
		go func() {
			defer wg.Done()
			w.consume(ctx, i, reader)
		}()
	}
	wg.Wait()
	log.Println("[Kafka Worker] Shutting down...")
}

func (w *ProvisionWorker) consume(ctx context.Context, id int, reader *kafka.Reader) {
	for {
		msg, err := reader.FetchMessage(ctx)
		if err != nil {
			if ctx.Err() != nil {
				return
			}
			log.Printf("[Kafka Worker %d] Read error: %v", id, err)
			select {
			case <-ctx.Done():
				return
			case <-time.After(time.Second):
			}
			continue
		}

		var req model.ProvisionRequest
		if err := json.Unmarshal(msg.Value, &req); err != nil {
			log.Printf("[Kafka Worker %d] Malformed JSON request: %v", id, err)
			if dlqErr := w.deadLetter(ctx, msg, fmt.Sprintf("malformed JSON: %v", err)); dlqErr != nil {
				log.Printf("[Kafka Worker %d] Could not dead-letter malformed message: %v", id, dlqErr)
				continue
			}
			if commitErr := reader.CommitMessages(ctx, msg); commitErr != nil {
				log.Printf("[Kafka Worker %d] Failed to commit malformed message: %v", id, commitErr)
			}
			continue
		}

		log.Printf("[Kafka Worker %d] Processing service [%s] (ID: %s, job: %s) for %s %q (installation %d)",
			id, req.ServiceName, req.ServiceID, req.JobID, req.OwnerType, req.OwnerLogin, req.InstallationID)
		metrics.JobsInFlight.Inc()
		started := time.Now()
		jobCtx, span := tracing.StartJob(ctx, msg.Headers, req.Action,
			attribute.String("devforge.job_id", req.JobID),
			attribute.String("devforge.service", req.ServiceName),
			attribute.String("devforge.template", req.TemplateName+" "+req.TemplateVersion))
		resp := w.executeProvision(jobCtx, req)
		metrics.JobsInFlight.Dec()
		span.SetAttributes(attribute.String("devforge.outcome", resp.Status))
		if resp.Status == statusFailed {
			tracing.Fail(span, resp.ErrorMessage)
		}
		if ctx.Err() != nil {
			span.End()
			return
		}
		metrics.ObserveJob(resp.Status, time.Since(started))
		switch resp.Status {
		case statusSkipped:
			log.Printf("[Kafka Worker %d] Skipped job %s: already handled", id, req.JobID)
		case statusFailed:
			log.Printf("[Kafka Worker %d] Provisioning failed for service [%s] (ID: %s): %s",
				id, resp.ServiceName, resp.ServiceID, resp.ErrorMessage)
		}
		if resp.Status != statusSkipped {
			if err := w.publishResponse(jobCtx, resp); err != nil {
				span.End()
				continue
			}
		}
		span.End()
		if err := reader.CommitMessages(ctx, msg); err != nil {
			log.Printf("[Kafka Worker %d] Failed to commit offset for service [%s]: %v", id, resp.ServiceName, err)
		}
	}
}

func validateRequest(req model.ProvisionRequest) error {
	if req.ContractVersion < model.MinContractVersion || req.ContractVersion > model.ContractVersion {
		return fmt.Errorf("unsupported contract version %d (expected %d-%d)",
			req.ContractVersion, model.MinContractVersion, model.ContractVersion)
	}
	switch req.Action {
	case "", model.ActionProvision:
	case model.ActionArchive, model.ActionDelete:
		if req.RepositoryID <= 0 {
			return errors.New("teardown request is missing repositoryId")
		}
	default:
		return fmt.Errorf("unsupported action %q", req.Action)
	}
	if req.JobID == "" || req.ServiceName == "" {
		return errors.New("request is missing jobId or serviceName")
	}
	if req.InstallationID <= 0 || req.OwnerLogin == "" {
		return errors.New("request is missing its GitHub destination")
	}
	if req.IsApplication() && req.ApplicationID == "" {
		return errors.New("application request is missing applicationId")
	}
	if req.OwnerType != model.OwnerTypeUser && req.OwnerType != model.OwnerTypeOrganization {
		return fmt.Errorf("unsupported owner type %q", req.OwnerType)
	}
	return nil
}

func (w *ProvisionWorker) executeProvision(ctx context.Context, req model.ProvisionRequest) model.ProvisionResponse {
	resp := model.ProvisionResponse{
		JobID:         req.JobID,
		ServiceID:     req.ServiceID,
		ApplicationID: req.ApplicationID,
		ServiceName:   req.ServiceName,
		Status:        statusFailed,
	}
	if err := validateRequest(req); err != nil {
		resp.ErrorMessage = fmt.Sprintf("invalid provisioning request: %v", err)
		return resp
	}
	if w.deps.JobTimeout > 0 {
		var cancel context.CancelFunc
		ctx, cancel = context.WithTimeout(ctx, w.deps.JobTimeout)
		defer cancel()
	}

	release, err := w.limiter.acquire(ctx, req.InstallationID)
	if err != nil {
		resp.ErrorMessage = fmt.Sprintf("timed out waiting for installation capacity: %v", err)
		return resp
	}
	defer release()

	claim, err := w.claim(ctx, req.JobID)
	if err != nil {
		resp.ErrorMessage = fmt.Sprintf("could not claim provisioning job: %v", err)
		return resp
	}
	if !claim.Proceed {
		resp.Status = statusSkipped
		return resp
	}
	if req.IsTeardown() {
		return w.executeTeardown(ctx, req, resp)
	}

	w.reportProgress(ctx, req, model.StageRendering)
	renderStarted := time.Now()
	renderCtx, renderSpan := tracing.Start(ctx, "render template")
	project, err := w.deps.Generator.Render(renderCtx, model.GenerationRequest{
		ServiceName:     req.ServiceName,
		TemplateName:    req.TemplateName,
		TemplateVersion: req.TemplateVersion,
		ArtifactDigest:  req.ArtifactDigest,
		PackageName:     req.PackageName,
		ClassName:       req.ClassName,
		Description:     req.Description,
		Variables:       req.Variables,
		Features:        req.Features,
		Services:        req.Services,
	})
	metrics.RenderDuration.WithLabelValues("provision").Observe(time.Since(renderStarted).Seconds())
	tracing.End(renderSpan, err)
	if err != nil {
		resp.ErrorMessage = fmt.Sprintf("generator failed: %v", err)
		return resp
	}

	client, tokens, err := w.deps.Clients.ForInstallation(req.InstallationID)
	if err != nil {
		resp.ErrorMessage = fmt.Sprintf("github auth failed: %v", err)
		return resp
	}

	w.reportProgress(ctx, req, model.StageCreatingRepository)
	repoCtx, repoSpan := tracing.Start(ctx, "create repository")
	repo, reused, err := ensureRepository(repoCtx, client, req, claim.RepositoryID)
	if errors.Is(err, github.ErrNotPermitted) && req.OwnerType == model.OwnerTypeUser && w.deps.UserTokens != nil {
		log.Printf("[Kafka Worker] Installation token cannot create repos for user %q; using the owner's user token", req.OwnerLogin)
		client, tokens, err = w.userTokenClient(repoCtx, req.JobID)
		if err != nil {
			tracing.End(repoSpan, err)
			resp.ErrorMessage = fmt.Sprintf("github user authorization failed: %v", err)
			return resp
		}
		repo, reused, err = ensureRepository(repoCtx, client, req, claim.RepositoryID)
	}
	tracing.End(repoSpan, err)
	if err != nil {
		if errors.Is(err, github.ErrRepositoryExists) {
			resp.ErrorMessage = fmt.Sprintf("a repository named %q already exists in %s", req.Repository(), req.OwnerLogin)
			return resp
		}
		resp.ErrorMessage = fmt.Sprintf("github repo creation failed: %v", err)
		return resp
	}
	if !reused && w.deps.Jobs != nil {
		if err := w.deps.Jobs.RecordRepository(ctx, req.JobID, repo.ID); err != nil {
			log.Printf("[Kafka Worker] Could not record repository %d for job %s: %v", repo.ID, req.JobID, err)
		}
	}

	w.reportProgress(ctx, req, model.StagePushing)
	warnings := w.addExtraFiles(ctx, client, req, project)
	pushCtx, pushSpan := tracing.Start(ctx, "push files")
	pushErr := w.push(pushCtx, project, repo.CloneURL, tokens, reused, req.Branch())
	tracing.End(pushSpan, pushErr)
	if pushErr != nil {
		cleanupCtx, cancel := context.WithTimeout(context.WithoutCancel(ctx), 30*time.Second)
		defer cancel()
		if deleteErr := client.DeleteRepository(cleanupCtx, req.OwnerLogin, req.Repository(), repo.ID); deleteErr != nil {
			log.Printf("[Kafka Worker] Failed to clean up repository [%s]: %v", req.Repository(), deleteErr)
		}
		resp.ErrorMessage = fmt.Sprintf("git push failed: %v", pushErr)
		return resp
	}

	resp.Status = statusCompleted
	resp.RepositoryURL = repo.HTMLURL
	resp.RepositoryID = repo.ID
	settingsCtx, settingsSpan := tracing.Start(ctx, "configure repository")
	resp.Warnings = append(warnings, applySettings(settingsCtx, client, req)...)
	settingsSpan.End()
	return resp
}

func (w *ProvisionWorker) push(ctx context.Context, project *generator.Project, remoteURL string, tokens git.TokenSource, force bool, branch string) error {
	var err error
	for attempt := range pushAttempts {
		if attempt > 0 {
			log.Printf("[Kafka Worker] Push to %s failed (attempt %d/%d): %v; retrying", remoteURL, attempt, pushAttempts, err)
			if waitErr := w.wait(ctx, attempt); waitErr != nil {
				return err
			}
			force = true
		}
		if err = w.deps.Pusher.PushProject(ctx, project, remoteURL, tokens, force, branch); err == nil {
			return nil
		}
	}
	return err
}

func (w *ProvisionWorker) wait(ctx context.Context, attempt int) error {
	d := w.deps.RetryBackoff << (attempt - 1)
	d = d/2 + time.Duration(rand.Int64N(int64(d)))
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(d):
		return nil
	}
}

func (w *ProvisionWorker) deadLetter(ctx context.Context, msg kafka.Message, reason string) error {
	if w.dlq == nil {
		return nil
	}
	headers := append([]kafka.Header{}, msg.Headers...)
	headers = append(headers,
		kafka.Header{Key: errorHeader, Value: []byte(reason)},
		kafka.Header{Key: "x-devforge-source", Value: []byte(fmt.Sprintf("%s/%d/%d", msg.Topic, msg.Partition, msg.Offset))},
	)
	return w.dlq.WriteMessages(ctx, kafka.Message{Key: msg.Key, Value: msg.Value, Headers: headers})
}

func (w *ProvisionWorker) executeTeardown(ctx context.Context, req model.ProvisionRequest, resp model.ProvisionResponse) model.ProvisionResponse {
	client, _, err := w.deps.Clients.ForInstallation(req.InstallationID)
	if err != nil {
		resp.ErrorMessage = fmt.Sprintf("github auth failed: %v", err)
		return resp
	}
	err = teardown(ctx, client, req)
	if errors.Is(err, github.ErrNotPermitted) && req.OwnerType == model.OwnerTypeUser && w.deps.UserTokens != nil {
		log.Printf("[Kafka Worker] Installation token cannot %s repo %d; using the owner's user token", req.Action, req.RepositoryID)
		client, _, err = w.userTokenClient(ctx, req.JobID)
		if err == nil {
			err = teardown(ctx, client, req)
		}
	}
	if errors.Is(err, github.ErrRepositoryNotFound) {
		log.Printf("[Kafka Worker] Repository %d is already gone or no longer accessible; nothing to %s", req.RepositoryID, req.Action)
		err = nil
	}
	if err != nil {
		resp.ErrorMessage = err.Error()
		return resp
	}
	resp.Status = statusCompleted
	resp.RepositoryID = req.RepositoryID
	return resp
}

func teardown(ctx context.Context, client RepoClient, req model.ProvisionRequest) error {
	if req.Action == model.ActionDelete {
		return client.DeleteRepositoryByID(ctx, req.RepositoryID)
	}
	return client.ArchiveRepositoryByID(ctx, req.RepositoryID)
}

func (w *ProvisionWorker) claim(ctx context.Context, jobID string) (backend.JobClaim, error) {
	if w.deps.Jobs == nil {
		return backend.JobClaim{Proceed: true}, nil
	}
	var lastErr error
	backoff := w.deps.ClaimBackoff
	for attempt := 0; attempt < 3; attempt++ {
		claim, err := w.deps.Jobs.ClaimJob(ctx, jobID)
		if err == nil {
			return claim, nil
		}
		lastErr = err
		select {
		case <-ctx.Done():
			return backend.JobClaim{}, ctx.Err()
		case <-time.After(backoff):
		}
		backoff *= 2
	}
	return backend.JobClaim{}, lastErr
}

func ensureRepository(ctx context.Context, client RepoClient, req model.ProvisionRequest, claimedID int64) (*github.Repository, bool, error) {
	if claimedID != 0 {
		if existing, err := client.GetRepository(ctx, req.OwnerLogin, req.Repository()); err == nil && existing.ID == claimedID {
			return existing, true, nil
		}
	}
	private := req.Visibility != "public"
	repo, err := client.CreateRepository(ctx, req.OwnerLogin, req.OwnerType, req.Repository(), req.Description, private)
	if errors.Is(err, github.ErrRepositoryExists) && claimedID != 0 {
		if existing, getErr := client.GetRepository(ctx, req.OwnerLogin, req.Repository()); getErr == nil && existing.ID == claimedID {
			return existing, true, nil
		}
	}
	return repo, false, err
}

func (w *ProvisionWorker) userTokenClient(ctx context.Context, jobID string) (RepoClient, git.TokenSource, error) {
	token, err := w.deps.UserTokens.UserToken(ctx, jobID)
	if err != nil {
		return nil, nil, err
	}
	client, err := w.deps.TokenClient(token)
	if err != nil {
		return nil, nil, err
	}
	return client, git.StaticToken(token), nil
}

func (w *ProvisionWorker) reportProgress(ctx context.Context, req model.ProvisionRequest, stage string) {
	if w.progress == nil {
		return
	}
	value, err := json.Marshal(model.ProgressEvent{
		JobID:         req.JobID,
		ServiceID:     req.ServiceID,
		ApplicationID: req.ApplicationID,
		Stage:         stage,
		At:            time.Now().UTC(),
	})
	if err != nil {
		return
	}
	if err := w.progress.WriteMessages(ctx, kafka.Message{Key: []byte(req.JobID), Value: value, Headers: tracing.Headers(ctx)}); err != nil {
		log.Printf("[Kafka Worker] Progress event %s for job %s not sent: %v", stage, req.JobID, err)
	}
}

func (w *ProvisionWorker) publishResponse(ctx context.Context, resp model.ProvisionResponse) error {
	payload, err := json.Marshal(resp)
	if err != nil {
		log.Printf("[Kafka Worker] Serialization error: %v", err)
		return err
	}

	message := kafka.Message{Key: []byte(resp.ServiceID), Value: payload, Headers: tracing.Headers(ctx)}
	for attempt := range publishAttempts {
		if attempt > 0 {
			if waitErr := w.wait(ctx, attempt); waitErr != nil {
				break
			}
		}
		if err = w.writer.WriteMessages(ctx, message); err == nil {
			break
		}
	}
	if err != nil {
		log.Printf("[Kafka Worker] Failed to send response for service [%s]: %v", resp.ServiceName, err)
		return err
	}
	log.Printf("[Kafka Worker] Published completion event for [%s] with status [%s]", resp.ServiceName, resp.Status)
	return nil
}

func (w *ProvisionWorker) Close() {
	for _, r := range w.readers {
		_ = r.Close()
	}
	if closer, ok := w.writer.(interface{ Close() error }); ok {
		_ = closer.Close()
	}
	if closer, ok := w.dlq.(interface{ Close() error }); ok {
		_ = closer.Close()
	}
	if closer, ok := w.progress.(interface{ Close() error }); ok {
		_ = closer.Close()
	}
}

type installationLimiter struct {
	limit int
	mu    sync.Mutex
	slots map[int64]chan struct{}
}

func newInstallationLimiter(limit int) *installationLimiter {
	return &installationLimiter{limit: limit, slots: map[int64]chan struct{}{}}
}

func (l *installationLimiter) acquire(ctx context.Context, installationID int64) (func(), error) {
	if l.limit <= 0 {
		return func() {}, nil
	}
	l.mu.Lock()
	slot, ok := l.slots[installationID]
	if !ok {
		slot = make(chan struct{}, l.limit)
		l.slots[installationID] = slot
	}
	l.mu.Unlock()
	select {
	case slot <- struct{}{}:
		return func() { <-slot }, nil
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}
