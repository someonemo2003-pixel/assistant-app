package main

import (
	"crypto/ecdsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"regexp"
	"sort"
	"strings"
)

// Index is modules-dist/index.json (signed by the GitHub workflow, see scripts/sign_modules.py).
type Index struct {
	API     int `json:"api"`
	Modules []struct {
		ID      string            `json:"id"`
		Version string            `json:"version"`
		Files   map[string]string `json:"files"`
	} `json:"modules"`
	Extension *struct {
		Version string            `json:"version"`
		Files   map[string]string `json:"files"`
	} `json:"extension"`
}

// verifySignature checks an ECDSA P-256 / SHA-256 signature (DER, base64) made with the modules key.
func verifySignature(data []byte, sigB64 string, pubB64 string) bool {
	der, err := base64.StdEncoding.DecodeString(strings.TrimSpace(pubB64))
	if err != nil {
		return false
	}
	k, err := x509.ParsePKIXPublicKey(der)
	if err != nil {
		return false
	}
	pub, ok := k.(*ecdsa.PublicKey)
	if !ok {
		return false
	}
	sig, err := base64.StdEncoding.DecodeString(strings.TrimSpace(sigB64))
	if err != nil {
		return false
	}
	h := sha256.Sum256(data)
	return ecdsa.VerifyASN1(pub, h[:], sig)
}

func sha256Hex(b []byte) string {
	h := sha256.Sum256(b)
	return hex.EncodeToString(h[:])
}

// parseIndex verifies the signature and parses the index.
func parseIndex(index []byte, sig string) (*Index, error) {
	if !verifySignature(index, sig, modulesPublicKey) {
		return nil, errors.New("index.json signature is wrong")
	}
	var ix Index
	if err := json.Unmarshal(index, &ix); err != nil {
		return nil, err
	}
	return &ix, nil
}

// blocklistEntry returns the blocklist module's version and the hash of its main.js from a verified index.
func (ix *Index) blocklistEntry() (string, string, error) {
	for _, m := range ix.Modules {
		if m.ID == "blocklist" {
			h := m.Files["main.js"]
			if h == "" {
				return "", "", errors.New("blocklist has no main.js")
			}
			return m.Version, h, nil
		}
	}
	return "", "", errors.New("no blocklist module")
}

var (
	sitesArray = regexp.MustCompile(`(?s)var\s+SITES\s*=\s*\[(.*?)\];`)
	appsArray  = regexp.MustCompile(`(?s)var\s+APPS\s*=\s*\[(.*?)\];`)
	jsString   = regexp.MustCompile(`'([^'\\]*)'|"([^"\\]*)"`)
	jsComment  = regexp.MustCompile(`(?m)//.*$`)
	domainRe   = regexp.MustCompile(`^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$`)
)

func jsStrings(body string) []string {
	body = jsComment.ReplaceAllString(body, "")
	var out []string
	for _, m := range jsString.FindAllStringSubmatch(body, -1) {
		s := m[1]
		if s == "" {
			s = m[2]
		}
		if s != "" {
			out = append(out, s)
		}
	}
	return out
}

// parseBlocklist reads the SITES and APPS arrays out of modules/blocklist/main.js.
// Sites are split into domains (blocked everywhere) and words (only the Edge extension can block "any site with
// this word"; the hosts file and the policies can't).
func parseBlocklist(js string) (domains, words, apps []string, err error) {
	m := sitesArray.FindStringSubmatch(js)
	if m == nil {
		return nil, nil, nil, errors.New("no SITES list in the blocklist")
	}
	seen := map[string]bool{}
	for _, s := range jsStrings(m[1]) {
		s = strings.ToLower(strings.TrimSpace(s))
		if seen[s] {
			continue
		}
		seen[s] = true
		if domainRe.MatchString(s) {
			domains = append(domains, s)
		} else if s != "" {
			words = append(words, s)
		}
	}
	if a := appsArray.FindStringSubmatch(js); a != nil {
		apps = jsStrings(a[1])
	}
	if len(domains) == 0 {
		return nil, nil, nil, fmt.Errorf("SITES has no domains")
	}
	return domains, words, apps, nil
}

// hostsNames expands the blocked domains (and the encrypted-DNS services) into the names written in the hosts file.
func hostsNames(domains []string) []string {
	set := map[string]bool{}
	for _, d := range domains {
		for _, p := range hostPrefixes {
			if p == "" {
				set[d] = true
			} else if !strings.HasPrefix(d, p+".") {
				set[p+"."+d] = true
			}
		}
		for _, x := range extraHosts[d] {
			set[x] = true
		}
	}
	for _, d := range dohHosts {
		set[d] = true
	}
	out := make([]string, 0, len(set))
	for k := range set {
		out = append(out, k)
	}
	sort.Strings(out)
	return out
}
