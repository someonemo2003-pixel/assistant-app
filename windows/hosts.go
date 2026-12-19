package main

import (
	"strings"
)

const (
	hostsBegin = "# >>> Nova (managed by Nova Guard: changes here are put back every minute)"
	hostsEnd   = "# <<< Nova"
)

// mergeHosts returns the hosts file with Nova's section (re)written at the end. Any other line that names one of the
// blocked hosts is dropped (the first match in hosts wins, so an earlier "1.2.3.4 facebook.com" would win over ours).
func mergeHosts(existing string, names []string) string {
	blocked := map[string]bool{}
	for _, n := range names {
		blocked[n] = true
	}
	var keep []string
	in := false
	for _, line := range strings.Split(strings.ReplaceAll(existing, "\r\n", "\n"), "\n") {
		t := strings.TrimSpace(line)
		if t == hostsBegin || strings.HasPrefix(t, "# >>> Nova") {
			in = true
			continue
		}
		if in {
			if strings.HasPrefix(t, hostsEnd) {
				in = false
			}
			continue
		}
		if t != "" && !strings.HasPrefix(t, "#") {
			fields := strings.Fields(strings.SplitN(t, "#", 2)[0])
			hit := false
			for _, f := range fields[1:] {
				if blocked[strings.ToLower(strings.TrimSuffix(f, "."))] {
					hit = true
					break
				}
			}
			if hit {
				continue
			}
		}
		keep = append(keep, line)
	}
	for len(keep) > 0 && strings.TrimSpace(keep[len(keep)-1]) == "" {
		keep = keep[:len(keep)-1]
	}
	var b strings.Builder
	for _, l := range keep {
		b.WriteString(l)
		b.WriteString("\r\n")
	}
	b.WriteString("\r\n" + hostsBegin + "\r\n")
	for _, n := range names {
		b.WriteString("0.0.0.0 " + n + "\r\n")
		b.WriteString(":: " + n + "\r\n")
	}
	b.WriteString(hostsEnd + "\r\n")
	return b.String()
}

// removeNovaHosts takes Nova's section out (used when the protection is removed).
func removeNovaHosts(existing string) string {
	var keep []string
	in := false
	for _, line := range strings.Split(strings.ReplaceAll(existing, "\r\n", "\n"), "\n") {
		t := strings.TrimSpace(line)
		if strings.HasPrefix(t, "# >>> Nova") {
			in = true
			continue
		}
		if in {
			if strings.HasPrefix(t, hostsEnd) {
				in = false
			}
			continue
		}
		keep = append(keep, line)
	}
	for len(keep) > 0 && strings.TrimSpace(keep[len(keep)-1]) == "" {
		keep = keep[:len(keep)-1]
	}
	return strings.Join(keep, "\r\n") + "\r\n"
}
