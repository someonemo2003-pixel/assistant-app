package main

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

// guard is the service's state: what it enforces and what it saw last.
type guard struct {
	mu          sync.Mutex
	domains     []string
	words       []string
	blVersion   string
	extVersion  string
	extID       string
	dnsFails    int
	restUntil   time.Time
	uninstallAt int64
	edgeLocked  bool
	lastNotify  time.Time
	lastSync    time.Time
	lastUpdate  time.Time
	prefCache   map[string]prefEntry
	status      Status
}

type prefEntry struct {
	mod   time.Time
	state extState
}

func newGuard() *guard {
	g := &guard{extID: extensionID(extensionPublicKey), prefCache: map[string]prefEntry{}}
	g.loadBlocklist()
	if b, err := os.ReadFile(dataFile("edge.ver")); err == nil {
		g.extVersion = strings.TrimSpace(string(b))
	}
	var u struct {
		At int64 `json:"at"`
	}
	if b, err := os.ReadFile(dataFile("uninstall.json")); err == nil && json.Unmarshal(b, &u) == nil {
		g.uninstallAt = u.At
	}
	return g
}

// loadBlocklist reads the last verified copy, or the one built into the exe.
func (g *guard) loadBlocklist() {
	js, err := os.ReadFile(dataFile("blocklist.js"))
	ver := ""
	if err == nil {
		if b, e := os.ReadFile(dataFile("blocklist.ver")); e == nil {
			ver = strings.TrimSpace(string(b))
		}
	} else {
		js = embeddedBlocklist
		ver = "built-in"
	}
	d, w, _, err := parseBlocklist(string(js))
	if err != nil && ver != "built-in" {
		d, w, _, err = parseBlocklist(string(embeddedBlocklist))
		ver = "built-in"
	}
	if err == nil {
		g.domains, g.words, g.blVersion = d, w, ver
	}
}

// enforce puts everything back. Called every 30 seconds.
func (g *guard) enforce() {
	g.mu.Lock()
	defer g.mu.Unlock()
	var errs []string
	note := func(err error) {
		if err != nil {
			errs = append(errs, err.Error())
		}
	}

	// 1) hosts
	names := hostsNames(g.domains)
	hostsOK := false
	if cur, err := os.ReadFile(hostsPath); err == nil {
		want := mergeHosts(string(cur), names)
		if want != string(cur) {
			os.Chmod(hostsPath, 0644) // clear read-only
			if err := os.WriteFile(hostsPath, []byte(want), 0644); err != nil {
				note(fmt.Errorf("hosts: %v", err))
			} else {
				hostsOK = true
				logf("hosts file put back (%d names)", len(names))
				flushDNS()
			}
		} else {
			hostsOK = true
		}
	} else {
		note(fmt.Errorf("hosts: %v", err))
	}

	// 2) family DNS (resting for a few minutes if it stopped answering, so the internet never stays down)
	dnsState := ""
	now := time.Now()
	switch {
	case now.Before(g.restUntil):
		dnsState = "resting until " + g.restUntil.Format("15:04")
	default:
		if !g.restUntil.IsZero() {
			g.restUntil = time.Time{}
			logf("DNS rest over: family filter back")
		}
		changed, err := ensureFamilyDNS()
		note(err)
		if len(changed) > 0 {
			logf("family DNS put back on: %s", strings.Join(changed, "; "))
		}
		if familyAnswers() {
			g.dnsFails = 0
			dnsState = "family"
		} else if internetUp() {
			// The internet works but the filter doesn't answer: keep it (stepping aside would open the door).
			g.dnsFails = 0
			dnsState = "family (not answering)"
		} else {
			g.dnsFails++
			dnsState = fmt.Sprintf("family (no answer %d)", g.dnsFails)
			if g.dnsFails >= 4 {
				// No internet at all (e.g. a Wi-Fi login page): automatic DNS for 5 minutes, then back.
				g.dnsFails = 0
				g.restUntil = now.Add(5 * time.Minute)
				resetDNS()
				logf("no answers for 2 minutes: automatic DNS until %s", g.restUntil.Format("15:04"))
				dnsState = "resting until " + g.restUntil.Format("15:04")
			}
		}
	}

	// 3) Edge: the extension in every profile
	profiles, locked := g.edgeProfiles()
	if locked && !g.edgeLocked {
		logf("Edge locked: the Nova extension is missing or off (%s)", strings.Join(profiles, "; "))
		if time.Since(g.lastNotify) > time.Hour {
			g.lastNotify = time.Now()
			go notifyUser("نوفا: Edge مقفول", "إضافة نوفا مش شغالة في Edge، فـ Edge مش هيفتح غير صفحاته لحد ما ترجّعها:\n"+
				"1. افتح edge://extensions\n2. شغّل Developer mode\n3. Load unpacked واختار الفولدر:\n"+edgeDir+"\n\nولو هي موجودة ومقفولة، شغّلها بس.")
		}
	} else if !locked && g.edgeLocked {
		logf("Edge unlocked: the extension is on everywhere")
	}
	g.edgeLocked = locked

	// 4) policies
	for _, e := range applyPolicies(g.domains, locked) {
		note(e)
	}

	g.status = Status{
		Version: version, At: now.Unix(), BlocklistVersion: g.blVersion, Sites: len(g.domains), HostsOK: hostsOK,
		DNS: dnsState, ExtensionVersion: g.extVersion, EdgeProfiles: profiles, EdgeLocked: locked,
		LastSync: unix(g.lastSync), LastUpdateCheck: unix(g.lastUpdate), UninstallAt: g.uninstallAt, Errors: errs,
	}
	if b, err := json.MarshalIndent(g.status, "", " "); err == nil {
		writeAtomic(dataFile("status.json"), b)
	}
	for _, e := range errs {
		logf("error: %s", e)
	}
}

func unix(t time.Time) int64 {
	if t.IsZero() {
		return 0
	}
	return t.Unix()
}

// edgeProfiles checks every Edge profile of every Windows user (all channels: stable, Beta, Dev, Canary).
// locked = some profile doesn't have the extension on.
func (g *guard) edgeProfiles() (out []string, locked bool) {
	roots, _ := filepath.Glob(filepath.Join(usersDir, "*", "AppData", "Local", "Microsoft", "Edge*", "User Data"))
	for _, root := range roots {
		dirs, _ := os.ReadDir(root)
		for _, d := range dirs {
			n := d.Name()
			if !d.IsDir() || (n != "Default" && !strings.HasPrefix(n, "Profile ")) {
				continue
			}
			p := filepath.Join(root, n)
			prefs := filepath.Join(p, "Preferences")
			secure := filepath.Join(p, "Secure Preferences")
			st1, err := os.Stat(prefs)
			if err != nil {
				continue
			}
			mod := st1.ModTime()
			if st2, err := os.Stat(secure); err == nil && st2.ModTime().After(mod) {
				mod = st2.ModTime()
			}
			e, ok := g.prefCache[p]
			if !ok || !e.mod.Equal(mod) {
				a, _ := os.ReadFile(prefs)
				b, _ := os.ReadFile(secure)
				e = prefEntry{mod: mod, state: extensionStateIn(g.extID, a, b)}
				g.prefCache[p] = e
			}
			user := strings.SplitN(strings.TrimPrefix(p, usersDir+`\`), `\`, 2)[0]
			channel := filepath.Base(filepath.Dir(root))
			out = append(out, fmt.Sprintf("%s / %s / %s: %s", user, channel, n, e.state))
			if e.state != extOn {
				locked = true
			}
		}
	}
	sort.Strings(out)
	return
}

// sync downloads the signed block list and extension when they changed. Called every 30 minutes.
func (g *guard) sync() error {
	index, err := get(modulesBase+"/index.json", 2<<20)
	if err != nil {
		return err
	}
	sig, err := get(modulesBase+"/index.sig", 4096)
	if err != nil {
		return err
	}
	ix, err := parseIndex(index, string(sig))
	if err != nil {
		return err
	}
	g.mu.Lock()
	blVer, extVer := g.blVersion, g.extVersion
	g.mu.Unlock()

	if v, hash, err := ix.blocklistEntry(); err == nil && v != blVer {
		js, err := get(modulesBase+"/blocklist/main.js", 1<<20)
		if err != nil {
			return err
		}
		if sha256Hex(js) != hash {
			return fmt.Errorf("blocklist main.js hash doesn't match the signed list")
		}
		d, w, _, err := parseBlocklist(string(js))
		if err != nil {
			return err
		}
		writeAtomic(dataFile("blocklist.js"), js)
		writeAtomic(dataFile("blocklist.ver"), []byte(v))
		g.mu.Lock()
		g.domains, g.words, g.blVersion = d, w, v
		g.mu.Unlock()
		logf("block list %s: %d sites", v, len(d))
	}

	if e := ix.Extension; e != nil && e.Version != extVer {
		files := map[string][]byte{}
		for name, hash := range e.Files {
			if strings.ContainsAny(name, `/\`) || strings.HasPrefix(name, ".") {
				continue
			}
			b, err := get(modulesBase+"/_edge/"+name, 4<<20)
			if err != nil {
				return err
			}
			if sha256Hex(b) != hash {
				return fmt.Errorf("extension %s: hash doesn't match the signed list", name)
			}
			files[name] = b
		}
		m, ok := files["manifest.json"]
		if !ok {
			return fmt.Errorf("extension has no manifest.json")
		}
		if files["manifest.json"], err = laptopManifest(m); err != nil {
			return err
		}
		os.MkdirAll(edgeDir, 0755)
		for name, b := range files {
			if name == "manifest.json" {
				continue
			}
			if err := writeAtomic(filepath.Join(edgeDir, name), b); err != nil {
				return err
			}
		}
		if err := writeAtomic(filepath.Join(edgeDir, "manifest.json"), files["manifest.json"]); err != nil {
			return err
		}
		writeAtomic(dataFile("edge.ver"), []byte(e.Version))
		g.mu.Lock()
		g.extVersion = e.Version
		g.mu.Unlock()
		logf("Edge extension %s written to %s (Edge uses it after a restart)", e.Version, edgeDir)
	}
	g.mu.Lock()
	g.lastSync = time.Now()
	g.mu.Unlock()
	return nil
}

func (g *guard) setUninstall(at int64) {
	g.mu.Lock()
	defer g.mu.Unlock()
	g.uninstallAt = at
	if at == 0 {
		os.Remove(dataFile("uninstall.json"))
		logf("uninstall cancelled")
		return
	}
	b, _ := json.Marshal(map[string]int64{"at": at})
	writeAtomic(dataFile("uninstall.json"), b)
	logf("uninstall requested: protection comes off at %s", time.Unix(at, 0).Format("2006-01-02 15:04"))
}

// ---------- log ----------

var logMu sync.Mutex

func logf(format string, a ...any) {
	logMu.Lock()
	defer logMu.Unlock()
	p := dataFile("nova.log")
	if st, err := os.Stat(p); err == nil && st.Size() > 1<<20 {
		os.Rename(p, p+".1")
	}
	f, err := os.OpenFile(p, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0644)
	if err != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s %s\r\n", time.Now().Format("2006-01-02 15:04:05"), fmt.Sprintf(format, a...))
}
