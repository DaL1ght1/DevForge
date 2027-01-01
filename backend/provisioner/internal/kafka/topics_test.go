package kafka

import (
	"context"
	"fmt"
	"os"
	"strings"
	"testing"
	"time"

	kafka "github.com/segmentio/kafka-go"
)

func partitionCount(t *testing.T, client *kafka.Client, topic string, want int) int {
	t.Helper()
	got := 0
	for deadline := time.Now().Add(10 * time.Second); time.Now().Before(deadline); time.Sleep(200 * time.Millisecond) {
		meta, err := client.Metadata(context.Background(), &kafka.MetadataRequest{Topics: []string{topic}})
		if err == nil && len(meta.Topics) == 1 && meta.Topics[0].Error == nil {
			if got = len(meta.Topics[0].Partitions); got == want {
				break
			}
		}
	}
	return got
}

func TestEnsureTopicsCreatesAndGrowsPartitions(t *testing.T) {
	brokers := os.Getenv("KAFKA_TEST_BROKERS")
	if brokers == "" {
		t.Skip("set KAFKA_TEST_BROKERS (for example localhost:29092) to run against Kafka")
	}
	list := strings.Split(brokers, ",")
	client := &kafka.Client{Addr: kafka.TCP(list...), Timeout: 10 * time.Second}
	fresh := fmt.Sprintf("ensure-test-%d", time.Now().UnixNano())
	small := fresh + "-small"

	created, err := client.CreateTopics(context.Background(), &kafka.CreateTopicsRequest{
		Topics: []kafka.TopicConfig{{Topic: small, NumPartitions: 1, ReplicationFactor: 1}},
	})
	if err != nil || created.Errors[small] != nil {
		t.Fatalf("creating %s: %v %v", small, err, created)
	}

	ensureTopics(list, 6, fresh, small)
	ensureTopics(list, 6, fresh, small)

	if got := partitionCount(t, client, fresh, 6); got != 6 {
		t.Errorf("new topic has %d partitions, want 6", got)
	}
	if got := partitionCount(t, client, small, 6); got != 6 {
		t.Errorf("existing topic has %d partitions, want 6", got)
	}
	_, _ = client.DeleteTopics(context.Background(), &kafka.DeleteTopicsRequest{Topics: []string{fresh, small}})
}
