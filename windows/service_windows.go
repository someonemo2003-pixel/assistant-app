package main

import (
	"encoding/json"
	"fmt"
	"os"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/svc"
	"golang.org/x/sys/windows/svc/mgr"
)

type novaService struct{}

func runService() {
	svc.Run(serviceName, &novaService{})
}

func (novaService) Execute(_ []string, r <-chan svc.ChangeRequest, s chan<- svc.Status) (bool, uint32) {
	s <- svc.Status{State: svc.StartPending}
	os.MkdirAll(dataDir, 0755)
	logf("Nova Guard %s starting", version)
	checkPendingUpdate()
	seedExtension()
	for _, e := range protectAll() {
		logf("protect: %v", e)
	}
	g := newGuard()
	g.enforce()
	s <- svc.Status{State: svc.Running, Accepts: svc.AcceptShutdown}

	tick := time.NewTicker(30 * time.Second)
	defer tick.Stop()
	started := time.Now()
	nextSync := started.Add(10 * time.Second)
	nextUpdate := started.Add(3 * time.Minute)
	nextProtect := started.Add(10 * time.Minute)
	confirmed := false
	for {
		select {
		case c := <-r:
			switch c.Cmd {
			case svc.Interrogate:
				s <- c.CurrentStatus
			case svc.Shutdown, svc.Stop:
				// Windows is shutting down (only SYSTEM may stop the service otherwise).
				logf("stopping (%v)", c.Cmd)
				s <- svc.Status{State: svc.StopPending}
				return false, 0
			case ctlRequestUninstall:
				if g.uninstallAt == 0 {
					g.setUninstall(time.Now().Add(uninstallDelayHours * time.Hour).Unix())
				}
				g.enforce()
			case ctlCancelUninstall:
				g.setUninstall(0)
				g.enforce()
			}
		case now := <-tick.C:
			if !confirmed && now.Sub(started) > 2*time.Minute {
				confirmed = true
				confirmUpdate()
			}
			if g.uninstallAt > 0 && now.Unix() >= g.uninstallAt {
				uninstallNow()
				s <- svc.Status{State: svc.StopPending}
				return false, 0
			}
			if now.After(nextSync) {
				nextSync = now.Add(30 * time.Minute)
				if err := g.sync(); err != nil {
					logf("sync: %v", err)
					nextSync = now.Add(5 * time.Minute)
				}
			}
			if now.After(nextUpdate) {
				nextUpdate = now.Add(6 * time.Hour)
				g.mu.Lock()
				g.lastUpdate = now
				g.mu.Unlock()
				if err := selfUpdate(); err != nil {
					logf("update: %v", err)
					nextUpdate = now.Add(time.Hour)
				}
			}
			if now.After(nextProtect) {
				nextProtect = now.Add(10 * time.Minute)
				for _, e := range protectAll() {
					logf("protect: %v", e)
				}
			}
			g.enforce()
		}
	}
}

// ---------- self-update ----------

type pendingUpdate struct {
	From  string `json:"from"`
	To    string `json:"to"`
	Tries int    `json:"tries"`
}

// selfUpdate downloads a newer signed release, swaps the exe, and exits so Windows restarts the service on it.
func selfUpdate() error {
	rel, err := get(releasesAPI, 4<<20)
	if err != nil {
		return err
	}
	v, exeURL, sigURL := pickUpdate(rel, version)
	if v == "" {
		return nil
	}
	exe, err := get(exeURL, 64<<20)
	if err != nil {
		return err
	}
	sig, err := get(sigURL, 4096)
	if err != nil {
		return err
	}
	if !verifySignature(exe, string(sig), modulesPublicKey) {
		return fmt.Errorf("%s: signature is wrong, not installed", v)
	}
	old := exePath + ".old"
	os.Remove(old)
	if err := os.Rename(exePath, old); err != nil {
		return err
	}
	if err := os.WriteFile(exePath, exe, 0755); err != nil {
		os.Rename(old, exePath)
		return err
	}
	b, _ := json.Marshal(pendingUpdate{From: version, To: v})
	writeAtomic(dataFile("update.json"), b)
	logf("updated %s -> %s: restarting", version, v)
	os.Exit(3) // not a clean stop: the recovery settings start the service again, on the new exe
	return nil
}

// checkPendingUpdate: a new exe that keeps failing to get through its first 2 minutes is swapped back.
func checkPendingUpdate() {
	b, err := os.ReadFile(dataFile("update.json"))
	if err != nil {
		os.Remove(exePath + ".old")
		return
	}
	var p pendingUpdate
	json.Unmarshal(b, &p)
	p.Tries++
	if p.Tries > 3 {
		if _, err := os.Stat(exePath + ".old"); err == nil {
			os.Remove(exePath + ".bad")
			os.Rename(exePath, exePath+".bad")
			os.Rename(exePath+".old", exePath)
			os.Remove(dataFile("update.json"))
			logf("update %s kept failing: back to %s", p.To, p.From)
			os.Exit(3)
		}
		os.Remove(dataFile("update.json"))
		return
	}
	b, _ = json.Marshal(p)
	writeAtomic(dataFile("update.json"), b)
}

func confirmUpdate() {
	if _, err := os.Stat(dataFile("update.json")); err == nil {
		os.Remove(dataFile("update.json"))
		os.Remove(exePath + ".old")
		logf("update to %s confirmed", version)
	}
}

// ---------- uninstall (after the cooling-off) ----------

func uninstallNow() {
	logf("cooling-off over: removing the protection")
	removePolicies()
	if cur, err := os.ReadFile(hostsPath); err == nil {
		os.WriteFile(hostsPath, []byte(removeNovaHosts(string(cur))), 0644)
	}
	resetDNS()
	unprotectAll()
	if m, err := mgr.Connect(); err == nil {
		if s, err := m.OpenService(serviceName); err == nil {
			s.Delete()
			s.Close()
		}
		m.Disconnect()
	}
	os.RemoveAll(dataDir)
	// The exe is in use: Windows deletes it at the next restart.
	for _, p := range []string{exePath, exePath + ".old", exePath + ".bad", programDir} {
		if from, err := windows.UTF16PtrFromString(p); err == nil {
			windows.MoveFileEx(from, nil, windows.MOVEFILE_DELAY_UNTIL_REBOOT)
		}
	}
}

// ---------- a message on the user's screen (from the service) ----------

var procWTSSendMessage = windows.NewLazySystemDLL("wtsapi32.dll").NewProc("WTSSendMessageW")

func notifyUser(title, text string) {
	session := windows.WTSGetActiveConsoleSessionId()
	if session == 0xFFFFFFFF {
		return
	}
	t, _ := windows.UTF16FromString(title)
	m, _ := windows.UTF16FromString(text)
	var resp uint32
	const style = 0x00000040 | 0x00100000 | 0x00080000 | 0x00040000 // MB_ICONINFORMATION | MB_RTLREADING | MB_RIGHT | MB_TOPMOST
	procWTSSendMessage.Call(0, uintptr(session),
		uintptr(unsafe.Pointer(&t[0])), uintptr((len(t)-1)*2),
		uintptr(unsafe.Pointer(&m[0])), uintptr((len(m)-1)*2),
		style, 120, uintptr(unsafe.Pointer(&resp)), 0)
}
