package main

import (
	"encoding/json"
	"strconv"
	"strings"
)

type release struct {
	Tag        string `json:"tag_name"`
	Draft      bool   `json:"draft"`
	Prerelease bool   `json:"prerelease"`
	Assets     []struct {
		Name string `json:"name"`
		URL  string `json:"browser_download_url"`
	} `json:"assets"`
}

// pickUpdate finds the newest Windows release that is newer than [current], with the exe and its signature.
func pickUpdate(releasesJSON []byte, current string) (ver, exeURL, sigURL string) {
	var rs []release
	if json.Unmarshal(releasesJSON, &rs) != nil {
		return
	}
	for _, r := range rs {
		if r.Draft || !strings.HasPrefix(r.Tag, releaseTag) {
			continue
		}
		v := strings.TrimPrefix(r.Tag, releaseTag)
		if !versionLess(current, v) || (ver != "" && !versionLess(ver, v)) {
			continue
		}
		var e, s string
		for _, a := range r.Assets {
			switch a.Name {
			case releaseAsset:
				e = a.URL
			case releaseAsset + ".sig":
				s = a.URL
			}
		}
		if e != "" && s != "" {
			ver, exeURL, sigURL = v, e, s
		}
	}
	return
}

// versionLess compares dotted versions ("0.1.10" > "0.1.9"); anything after a "-" is ignored, and a dev build is
// older than every release.
func versionLess(a, b string) bool {
	pa, pb := versionParts(a), versionParts(b)
	for i := 0; i < len(pa) || i < len(pb); i++ {
		var x, y int
		if i < len(pa) {
			x = pa[i]
		}
		if i < len(pb) {
			y = pb[i]
		}
		if x != y {
			return x < y
		}
	}
	return false
}

func versionParts(v string) []int {
	v = strings.SplitN(strings.TrimPrefix(v, "v"), "-", 2)[0]
	var out []int
	for _, p := range strings.Split(v, ".") {
		n, err := strconv.Atoi(p)
		if err != nil {
			return []int{0}
		}
		out = append(out, n)
	}
	return out
}
