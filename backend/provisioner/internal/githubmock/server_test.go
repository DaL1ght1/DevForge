package githubmock_test

import (
	"context"
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/pem"
	"net/http/httptest"
	"reflect"
	"testing"
	"time"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/git"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/githubmock"
)

func appKey(t *testing.T) []byte {
	t.Helper()
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	return pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(key)})
}

func TestProvisioningPathAgainstTheMock(t *testing.T) {
	mock := githubmock.New("", 0)
	srv := httptest.NewServer(mock)
	defer srv.Close()
	mock.SetBaseURL(srv.URL)
	if err := github.SetAPIURL(srv.URL); err != nil {
		t.Fatal(err)
	}
	defer func() { _ = github.SetAPIURL("") }()

	client, tokens, err := github.NewClientFactory(1, appKey(t)).ForInstallation(7)
	if err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()

	repo, err := client.CreateRepository(ctx, "acme", "Organization", "orders", "", true)
	if err != nil {
		t.Fatalf("create: %v", err)
	}
	if _, err := client.CreateRepository(ctx, "acme", "Organization", "orders", "", true); err == nil {
		t.Fatal("a second repository with the same name should be refused")
	}
	project := &generator.Project{Files: []generator.File{
		{Path: "README.md", Content: []byte("# orders\n")},
		{Path: "src/main.go", Content: []byte("package main\n")},
	}}
	if err := git.NewPusher().PushProject(ctx, project, repo.CloneURL, tokens, false, "main"); err != nil {
		t.Fatalf("push: %v", err)
	}
	files, err := mock.Files("acme", "orders", "main")
	if err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(files, []string{"README.md", "src/main.go"}) {
		t.Fatalf("pushed files %v", files)
	}
	if err := client.ProtectBranch(ctx, "acme", "orders", "main", true); err != nil {
		t.Fatalf("protect: %v", err)
	}
	if stats := mock.Stats(); stats.Repositories != 1 || stats.Pushes != 1 {
		t.Fatalf("stats %+v", stats)
	}
}
