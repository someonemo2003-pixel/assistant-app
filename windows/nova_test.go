package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func TestRealSignedIndex(t *testing.T) {
	index, _ := os.ReadFile("testdata/index.json")
	sig, _ := os.ReadFile("testdata/index.sig")
	ix, err := parseIndex(index, string(sig))
	if err != nil {
		t.Fatal(err)
	}
	if v, h, err := ix.blocklistEntry(); err != nil || v == "" || len(h) != 64 {
		t.Fatalf("blocklist entry: %q %q %v", v, h, err)
	}
	if ix.Extension == nil || ix.Extension.Files["manifest.json"] == "" {
		t.Fatal("no extension in the index")
	}
	tampered := strings.Replace(string(index), "blocklist", "blocklisx", 1)
	if _, err := parseIndex([]byte(tampered), string(sig)); err == nil {
		t.Fatal("a changed index passed")
	}
}

func TestSignatureLikePython(t *testing.T) {
	k, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	der, _ := x509.MarshalPKIXPublicKey(&k.PublicKey)
	data := []byte("nova-windows.exe bytes")
	h := sha256.Sum256(data)
	sig, _ := ecdsa.SignASN1(rand.Reader, k, h[:])
	pub := base64.StdEncoding.EncodeToString(der)
	if !verifySignature(data, base64.StdEncoding.EncodeToString(sig), pub) {
		t.Fatal("good signature refused")
	}
	if verifySignature([]byte("other"), base64.StdEncoding.EncodeToString(sig), pub) {
		t.Fatal("bad signature accepted")
	}
}

func TestParseRealBlocklist(t *testing.T) {
	js, err := os.ReadFile("../modules/blocklist/main.js")
	if err != nil {
		t.Fatal(err)
	}
	d, w, apps, err := parseBlocklist(string(js))
	if err != nil {
		t.Fatal(err)
	}
	has := func(l []string, s string) bool {
		for _, x := range l {
			if x == s {
				return true
			}
		}
		return false
	}
	for _, s := range []string{"facebook.com", "instagram.com", "tiktok.com", "t.me", "web.telegram.org"} {
		if !has(d, s) {
			t.Errorf("missing domain %s", s)
		}
	}
	if !has(w, "chess") || has(d, "chess") {
		t.Errorf("chess should be a word: %v", w)
	}
	if !has(apps, "com.instagram.android") {
		t.Errorf("apps not read")
	}
	names := hostsNames(d)
	for _, s := range []string{"www.facebook.com", "m.facebook.com", "i.instagram.com", "dns.google", "web.telegram.org"} {
		if !has(names, s) {
			t.Errorf("hosts missing %s", s)
		}
	}
	if has(names, "www.www.facebook.com") || has(names, "web.web.telegram.org") {
		t.Error("doubled prefix")
	}
}

func TestMergeHosts(t *testing.T) {
	orig := "# Copyright\r\n127.0.0.1 localhost\r\n1.2.3.4 facebook.com # sneaky\r\n10.0.0.5 printer.lan\r\n"
	names := []string{"facebook.com", "www.facebook.com"}
	a := mergeHosts(orig, names)
	if strings.Contains(a, "1.2.3.4") {
		t.Error("conflicting line kept")
	}
	if !strings.Contains(a, "127.0.0.1 localhost") || !strings.Contains(a, "printer.lan") {
		t.Error("user lines lost")
	}
	if !strings.Contains(a, "0.0.0.0 www.facebook.com\r\n") || !strings.Contains(a, ":: facebook.com\r\n") {
		t.Error("block lines missing")
	}
	if b := mergeHosts(a, names); b != a {
		t.Error("not stable: a second pass changed the file")
	}
	r := removeNovaHosts(a)
	if strings.Contains(r, "Nova") || strings.Contains(r, "0.0.0.0") || !strings.Contains(r, "printer.lan") {
		t.Errorf("remove: %q", r)
	}
}

func TestExtensionID(t *testing.T) {
	// Worked out independently (Python): sha256 of the key, first 32 hex digits mapped 0-f -> a-p.
	if id := extensionID(extensionPublicKey); id != "fdhhfkaplpkndlmmnlaebnjjpfciokol" {
		t.Fatalf("id %s", id)
	}
	m, err := laptopManifest([]byte(`{"manifest_version":3,"name":"Nova for Edge","version":"2.10.0"}`))
	if err != nil {
		t.Fatal(err)
	}
	var x map[string]any
	json.Unmarshal(m, &x)
	if x["key"] != extensionPublicKey || x["version"] != "2.10.0" {
		t.Fatalf("manifest: %s", m)
	}
}

func TestExtensionState(t *testing.T) {
	id := "fdhhfkaplpkndlmmnlaebnjjpfciokol"
	on := []byte(`{"extensions":{"settings":{"` + id + `":{"location":4,"path":"C:\\ProgramData\\Nova\\edge"}}}}`)
	offList := []byte(`{"extensions":{"settings":{"` + id + `":{"location":4,"disable_reasons":[1]}}}}`)
	offOld := []byte(`{"extensions":{"settings":{"` + id + `":{"state":0}}}}`)
	offBits := []byte(`{"extensions":{"settings":{"` + id + `":{"disable_reasons":2}}}}`)
	other := []byte(`{"extensions":{"settings":{"abc":{}}}}`)
	cases := []struct {
		files [][]byte
		want  extState
	}{
		{[][]byte{other, on}, extOn},
		{[][]byte{on, offList}, extDisabled},
		{[][]byte{offOld}, extDisabled},
		{[][]byte{offBits}, extDisabled},
		{[][]byte{other, nil}, extMissing},
		{[][]byte{[]byte("not json"), on}, extOn},
		{[][]byte{[]byte(`{"extensions":{"settings":{"` + id + `":{"disable_reasons":[]}}}}`)}, extOn},
	}
	for i, c := range cases {
		if got := extensionStateIn(id, c.files...); got != c.want {
			t.Errorf("case %d: %v, want %v", i, got, c.want)
		}
	}
}

func TestPickUpdate(t *testing.T) {
	rel := `[
	 {"tag_name":"v7.7.17","assets":[{"name":"app.apk","browser_download_url":"x"}]},
	 {"tag_name":"win-v0.1.2","assets":[{"name":"nova-windows.exe","browser_download_url":"e2"},{"name":"nova-windows.exe.sig","browser_download_url":"s2"}]},
	 {"tag_name":"win-v0.1.10","assets":[{"name":"nova-windows.exe","browser_download_url":"e10"},{"name":"nova-windows.exe.sig","browser_download_url":"s10"}]},
	 {"tag_name":"win-v0.2.0","draft":true,"assets":[{"name":"nova-windows.exe","browser_download_url":"d"},{"name":"nova-windows.exe.sig","browser_download_url":"d"}]},
	 {"tag_name":"win-v0.3.0","assets":[{"name":"nova-windows.exe","browser_download_url":"nosig"}]}
	]`
	if v, e, s := pickUpdate([]byte(rel), "0.1.0"); v != "0.1.10" || e != "e10" || s != "s10" {
		t.Fatalf("got %s %s %s", v, e, s)
	}
	if v, _, _ := pickUpdate([]byte(rel), "0.1.10"); v != "" {
		t.Fatalf("no update expected, got %s", v)
	}
	if v, _, _ := pickUpdate([]byte(rel), "0.0.0-dev"); v != "0.1.10" {
		t.Fatalf("dev build: %s", v)
	}
	if !versionLess("0.1.9", "0.1.10") || versionLess("1.0", "0.9.9") || versionLess("0.1.0", "0.1") {
		t.Fatal("versionLess")
	}
}
