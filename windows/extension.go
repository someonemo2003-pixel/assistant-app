package main

import (
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
)

// extensionID is the id Chromium gives an extension with this "key": the first 16 bytes of SHA-256 of the key,
// each hex digit 0-f written as a-p.
func extensionID(keyB64 string) string {
	der, err := base64.StdEncoding.DecodeString(keyB64)
	if err != nil {
		return ""
	}
	h := sha256.Sum256(der)
	out := make([]byte, 32)
	for i := 0; i < 16; i++ {
		out[2*i] = 'a' + h[i]>>4
		out[2*i+1] = 'a' + h[i]&0x0f
	}
	return string(out)
}

// laptopManifest adds the fixed "key" to the extension's manifest.json (keeps every other field as it is).
func laptopManifest(manifest []byte) ([]byte, error) {
	var m map[string]json.RawMessage
	if err := json.Unmarshal(manifest, &m); err != nil {
		return nil, err
	}
	k, _ := json.Marshal(extensionPublicKey)
	m["key"] = k
	return json.MarshalIndent(m, "", "  ")
}

// extState is what one Edge profile says about the Nova extension.
type extState int

const (
	extMissing extState = iota
	extDisabled
	extOn
)

func (s extState) String() string {
	return [...]string{"مش متركّبة", "مقفولة", "شغالة"}[s]
}

// extensionStateIn reads a profile's Preferences / Secure Preferences JSON and says whether the extension is there
// and on. "Off" in either file wins; a file that can't be parsed counts as saying nothing.
func extensionStateIn(id string, files ...[]byte) extState {
	found, off := false, false
	for _, f := range files {
		if len(f) == 0 {
			continue
		}
		var p struct {
			Extensions struct {
				Settings map[string]map[string]json.RawMessage `json:"settings"`
			} `json:"extensions"`
		}
		if json.Unmarshal(f, &p) != nil {
			continue
		}
		e, ok := p.Extensions.Settings[id]
		if !ok {
			continue
		}
		if raw, ok := e["uninstalled"]; ok && string(raw) == "true" {
			return extMissing
		}
		found = true
		if raw, ok := e["disable_reasons"]; ok && disabledReasons(raw) {
			off = true
		}
		if raw, ok := e["state"]; ok {
			var n int
			if json.Unmarshal(raw, &n) == nil && n == 0 {
				off = true
			}
		}
	}
	switch {
	case !found:
		return extMissing
	case off:
		return extDisabled
	}
	return extOn
}

// disabledReasons: older builds keep a bit field (0 = none), newer ones a list (empty = none).
func disabledReasons(raw json.RawMessage) bool {
	var n int
	if json.Unmarshal(raw, &n) == nil {
		return n != 0
	}
	var l []json.RawMessage
	if json.Unmarshal(raw, &l) == nil {
		return len(l) > 0
	}
	return false
}
