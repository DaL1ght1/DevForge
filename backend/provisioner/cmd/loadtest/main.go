// Command loadtest measures how the provisioning worker scales. It starts the in-memory GitHub
// mock and one or more worker replicas in this process, all in one Kafka consumer group on fresh
// topics, publishes a burst of provision requests and reports how long each took to come back.
package main

import (
	"context"
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/json"
	"encoding/pem"
	"flag"
	"fmt"
	"io"
	"log"
	"net/http/httptest"
	"os"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/git"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/githubmock"
	provKafka "devforge/provisioner/internal/kafka"
	"devforge/provisioner/internal/model"

	kafka "github.com/segmentio/kafka-go"
)

type settings struct {
	brokers         []string
	templatesDir    string
	template        string
	jobs            int
	replicas        []int
	concurrency     int
	perInstallation int
	installations   int
	partitions      int
	latency         time.Duration
	timeout         time.Duration
}

type result struct {
	replicas  int
	completed int
	failed    int
	wall      time.Duration
	latencies []time.Duration
}

func main() {
	var s settings
	brokers := flag.String("brokers", "localhost:29092", "Kafka bootstrap servers")
	replicas := flag.String("replicas", "1,2,4", "worker replica counts to compare")
	flag.StringVar(&s.templatesDir, "templates", "../templates", "templates folder")
	flag.StringVar(&s.template, "template", "spring_Boot_Maven", "template to render")
	flag.IntVar(&s.jobs, "jobs", 50, "provision requests per run")
	flag.IntVar(&s.concurrency, "concurrency", 4, "PROVISION_CONCURRENCY of each replica")
	flag.IntVar(&s.perInstallation, "per-installation", 2, "PROVISION_PER_INSTALLATION of each replica")
	flag.IntVar(&s.installations, "installations", 10, "GitHub installations the jobs are spread over")
	flag.IntVar(&s.partitions, "partitions", 12, "partitions of the request topic")
	flag.DurationVar(&s.latency, "latency", 150*time.Millisecond, "added latency of each GitHub REST call")
	flag.DurationVar(&s.timeout, "timeout", 5*time.Minute, "longest a run may take")
	verbose := flag.Bool("v", false, "keep worker logs")
	flag.Parse()
	s.brokers = strings.Split(*brokers, ",")
	for _, r := range strings.Split(*replicas, ",") {
		n, err := strconv.Atoi(strings.TrimSpace(r))
		if err != nil || n < 1 {
			log.Fatalf("bad replica count %q", r)
		}
		s.replicas = append(s.replicas, n)
	}

	mock := githubmock.New("", s.latency)
	srv := httptest.NewServer(mock)
	defer srv.Close()
	mock.SetBaseURL(srv.URL)
	if err := github.SetAPIURL(srv.URL); err != nil {
		log.Fatal(err)
	}
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		log.Fatal(err)
	}
	pemKey := pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(key)})

	report := log.New(os.Stdout, "", 0)
	if !*verbose {
		log.SetOutput(io.Discard)
	}
	report.Printf("%d jobs of %s, %d installations, %s per GitHub call, %d partitions, %d consumers and %d jobs per installation per replica\n",
		s.jobs, s.template, s.installations, s.latency, s.partitions, s.concurrency, s.perInstallation)
	report.Println("| Replicas | Completed | Failed | Wall time | Throughput | p50 | p95 | max |")
	report.Println("|---:|---:|---:|---:|---:|---:|---:|---:|")
	for _, n := range s.replicas {
		r, err := run(s, n, pemKey)
		if err != nil {
			report.Fatalf("replicas=%d: %v", n, err)
		}
		report.Printf("| %d | %d | %d | %s | %.1f jobs/s | %s | %s | %s |\n", r.replicas, r.completed, r.failed,
			round(r.wall), float64(r.completed)/r.wall.Seconds(),
			round(pct(r.latencies, 0.5)), round(pct(r.latencies, 0.95)), round(pct(r.latencies, 1)))
	}
	stats := mock.Stats()
	report.Printf("\nGitHub mock: %d repositories, %d pushes, %d REST calls\n", stats.Repositories, stats.Pushes, stats.RESTRequests)
}

func run(s settings, replicas int, key []byte) (result, error) {
	prefix := fmt.Sprintf("loadtest-%d-r%d", time.Now().UnixNano(), replicas)
	requestTopic, responseTopic := prefix+"-requestTopic", prefix+"-responseTopic"
	ctx, cancel := context.WithTimeout(context.Background(), s.timeout)
	defer cancel()

	factory := github.NewClientFactory(1, key)
	var workers sync.WaitGroup
	workerCtx, stopWorkers := context.WithCancel(ctx)
	for range replicas {
		w := provKafka.NewProvisionWorker(provKafka.Options{
			Brokers: s.brokers, RequestTopic: requestTopic, ResponseTopic: responseTopic,
			GroupID: prefix, Concurrency: s.concurrency, Partitions: s.partitions,
		}, provKafka.Dependencies{
			Generator:       generator.NewProjectGenerator(s.templatesDir),
			Clients:         provKafka.InstallationClients(factory),
			TokenClient:     provKafka.UserTokenClients,
			Pusher:          git.NewPusher(),
			PerInstallation: s.perInstallation,
			JobTimeout:      2 * time.Minute,
		})
		workers.Add(1)
		go func() {
			defer workers.Done()
			w.Start(workerCtx)
		}()
	}
	defer func() {
		stopWorkers()
		workers.Wait()
	}()

	if err := waitForGroup(ctx, s, replicas*s.concurrency, prefix); err != nil {
		return result{}, err
	}

	responses := make(chan kafka.Message, s.jobs)
	for partition := range s.partitions {
		reader := kafka.NewReader(kafka.ReaderConfig{
			Brokers: s.brokers, Topic: responseTopic, Partition: partition,
			MinBytes: 1, MaxBytes: 10e6, MaxWait: 100 * time.Millisecond,
		})
		defer func() { _ = reader.Close() }()
		go func() {
			for {
				msg, err := reader.ReadMessage(workerCtx)
				if err != nil {
					return
				}
				responses <- msg
			}
		}()
	}
	writer := &kafka.Writer{Addr: kafka.TCP(s.brokers...), Topic: requestTopic, Balancer: &kafka.Hash{}, RequiredAcks: kafka.RequireAll, BatchTimeout: 5 * time.Millisecond}
	defer func() { _ = writer.Close() }()
	sent := make(map[string]time.Time, s.jobs)
	messages := make([]kafka.Message, 0, s.jobs)
	for i := range s.jobs {
		id := fmt.Sprintf("%s-%03d", prefix, i)
		req := model.ProvisionRequest{
			ContractVersion: 4, JobID: id, ServiceID: id,
			ServiceName:  fmt.Sprintf("svc-%d-%03d", replicas, i),
			TemplateName: s.template, TemplateVersion: "ci",
			PackageName: "com.example.load", ClassName: "Load", Description: "load test",
			InstallationID: int64(i%s.installations + 1), OwnerLogin: fmt.Sprintf("org-%d", i%s.installations+1),
			OwnerType: "Organization", Visibility: "private",
		}
		payload, err := json.Marshal(req)
		if err != nil {
			return result{}, err
		}
		messages = append(messages, kafka.Message{Key: []byte(id), Value: payload})
	}
	started := time.Now()
	for _, m := range messages {
		sent[string(m.Key)] = started
	}
	if err := writer.WriteMessages(ctx, messages...); err != nil {
		return result{}, fmt.Errorf("publishing requests: %w", err)
	}

	r := result{replicas: replicas}
	seen := map[string]bool{}
	for len(seen) < s.jobs {
		var msg kafka.Message
		select {
		case msg = <-responses:
		case <-ctx.Done():
			return result{}, fmt.Errorf("after %d of %d responses: %w", len(seen), s.jobs, ctx.Err())
		}
		var resp model.ProvisionResponse
		if json.Unmarshal(msg.Value, &resp) != nil || seen[resp.ServiceID] {
			continue
		}
		at, ok := sent[resp.ServiceID]
		if !ok {
			continue
		}
		seen[resp.ServiceID] = true
		r.latencies = append(r.latencies, time.Since(at))
		if resp.Status == "COMPLETED" {
			r.completed++
		} else {
			r.failed++
			if r.failed == 1 {
				fmt.Fprintf(os.Stderr, "first failure: %s\n", resp.ErrorMessage)
			}
		}
	}
	r.wall = time.Since(started)
	return r, nil
}

// waitForGroup returns once every consumer of the run has joined the group and it is stable, so
// the timed part of a run does not include consumer-group rebalancing.
func waitForGroup(ctx context.Context, s settings, members int, group string) error {
	client := &kafka.Client{Addr: kafka.TCP(s.brokers...)}
	deadline := time.Now().Add(90 * time.Second)
	for time.Now().Before(deadline) {
		resp, err := client.DescribeGroups(ctx, &kafka.DescribeGroupsRequest{GroupIDs: []string{group}})
		if err == nil && len(resp.Groups) == 1 && resp.Groups[0].GroupState == "Stable" && len(resp.Groups[0].Members) == members {
			return nil
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(500 * time.Millisecond):
		}
	}
	return fmt.Errorf("consumer group %s did not settle", group)
}

func pct(values []time.Duration, q float64) time.Duration {
	if len(values) == 0 {
		return 0
	}
	sorted := slices.Clone(values)
	slices.Sort(sorted)
	i := int(q*float64(len(sorted))+0.5) - 1
	return sorted[min(max(i, 0), len(sorted)-1)]
}

func round(d time.Duration) time.Duration {
	if d > 10*time.Second {
		return d.Round(100 * time.Millisecond)
	}
	return d.Round(10 * time.Millisecond)
}
