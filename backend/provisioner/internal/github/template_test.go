package github

import (
	"archive/tar"
	"archive/zip"
	"bytes"
	"compress/gzip"
	"errors"
	"io"
	"sort"
	"testing"
)

type tarEntry struct {
	name     string
	body     string
	typeflag byte
}

func tarball(t *testing.T, entries ...tarEntry) []byte {
	t.Helper()
	var buf bytes.Buffer
	gz := gzip.NewWriter(&buf)
	tw := tar.NewWriter(gz)
	_ = tw.WriteHeader(&tar.Header{Name: "pax_global_header", Typeflag: tar.TypeXGlobalHeader})
	for _, e := range entries {
		flag := e.typeflag
		if flag == 0 {
			flag = tar.TypeReg
		}
		h := &tar.Header{Name: e.name, Typeflag: flag, Mode: 0o644, Size: int64(len(e.body))}
		if flag != tar.TypeReg {
			h.Size = 0
			h.Linkname = "../../etc/passwd"
		}
		if err := tw.WriteHeader(h); err != nil {
			t.Fatal(err)
		}
		if flag == tar.TypeReg {
			if _, err := tw.Write([]byte(e.body)); err != nil {
				t.Fatal(err)
			}
		}
	}
	_ = tw.Close()
	_ = gz.Close()
	return buf.Bytes()
}

func zipNames(t *testing.T, data []byte) map[string]string {
	t.Helper()
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		t.Fatal(err)
	}
	out := map[string]string{}
	for _, f := range zr.File {
		rc, _ := f.Open()
		b, _ := io.ReadAll(rc)
		_ = rc.Close()
		out[f.Name] = string(b)
	}
	return out
}

var limits = TemplateLimits{MaxFiles: 10, MaxBytes: 1000}

func TestExtractTemplateKeepsOnlyTheFolder(t *testing.T) {
	data, err := ExtractTemplate(bytes.NewReader(tarball(t,
		tarEntry{name: "acme-repo-abc/README.md", body: "root"},
		tarEntry{name: "acme-repo-abc/templates/svc/", typeflag: tar.TypeDir},
		tarEntry{name: "acme-repo-abc/templates/svc/template.yaml", body: "name: x"},
		tarEntry{name: "acme-repo-abc/templates/svc/base/a.txt", body: "a"},
		tarEntry{name: "acme-repo-abc/templates/svc2/template.yaml", body: "other"},
	)), "templates/svc", limits)
	if err != nil {
		t.Fatal(err)
	}
	got := zipNames(t, data)
	names := make([]string, 0, len(got))
	for n := range got {
		names = append(names, n)
	}
	sort.Strings(names)
	if len(names) != 2 || names[0] != "base/a.txt" || names[1] != "template.yaml" {
		t.Fatalf("unexpected files %v", names)
	}
}

func TestExtractTemplateAtRepositoryRoot(t *testing.T) {
	data, err := ExtractTemplate(bytes.NewReader(tarball(t,
		tarEntry{name: "acme-repo-abc/template.yaml", body: "name: x"},
	)), "", limits)
	if err != nil {
		t.Fatal(err)
	}
	if zipNames(t, data)["template.yaml"] != "name: x" {
		t.Fatal("manifest missing")
	}
}

func TestExtractTemplateRejections(t *testing.T) {
	cases := map[string]struct {
		entries []tarEntry
		want    error
	}{
		"no manifest": {[]tarEntry{{name: "r/svc/a.txt", body: "a"}}, ErrTemplateNotFound},
		"symlink": {[]tarEntry{
			{name: "r/svc/template.yaml", body: "x"},
			{name: "r/svc/link", typeflag: tar.TypeSymlink},
		}, ErrUnsafeTemplate},
		"too big": {[]tarEntry{
			{name: "r/svc/template.yaml", body: string(make([]byte, 1001))},
		}, ErrTemplateTooLarge},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			_, err := ExtractTemplate(bytes.NewReader(tarball(t, tc.entries...)), "svc", limits)
			if !errors.Is(err, tc.want) {
				t.Fatalf("got %v, want %v", err, tc.want)
			}
		})
	}
}

func TestCleanFolder(t *testing.T) {
	for in, want := range map[string]string{"": "", "/": "", "a/b/": "a/b", "./a": "a", "a\\b": "a/b"} {
		got, err := cleanFolder(in)
		if err != nil || got != want {
			t.Fatalf("cleanFolder(%q) = %q, %v", in, got, err)
		}
	}
	for _, bad := range []string{"..", "../x", "a/../../x", "C:/x"} {
		if _, err := cleanFolder(bad); !errors.Is(err, ErrInvalidPath) {
			t.Fatalf("cleanFolder(%q) accepted", bad)
		}
	}
}
