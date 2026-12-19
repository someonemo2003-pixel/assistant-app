package main

import (
	"context"
	"fmt"
	"net"
	"os/exec"
	"strings"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

type adapter struct {
	index uint32
	name  string
	dns   []string
}

// adapters lists the network cards that are up (not loopback), with the DNS servers each one uses now.
func adapters() ([]adapter, error) {
	size := uint32(16 * 1024)
	var buf []byte
	for i := 0; i < 4; i++ {
		buf = make([]byte, size)
		err := windows.GetAdaptersAddresses(windows.AF_UNSPEC, windows.GAA_FLAG_SKIP_ANYCAST|windows.GAA_FLAG_SKIP_MULTICAST, 0,
			(*windows.IpAdapterAddresses)(unsafe.Pointer(&buf[0])), &size)
		if err == nil {
			break
		}
		if err != windows.ERROR_BUFFER_OVERFLOW {
			return nil, err
		}
		buf = nil
	}
	if buf == nil {
		return nil, fmt.Errorf("GetAdaptersAddresses: buffer")
	}
	var out []adapter
	for a := (*windows.IpAdapterAddresses)(unsafe.Pointer(&buf[0])); a != nil; a = a.Next {
		if a.OperStatus != windows.IfOperStatusUp || a.IfType == windows.IF_TYPE_SOFTWARE_LOOPBACK {
			continue
		}
		idx := a.IfIndex
		if idx == 0 {
			idx = a.Ipv6IfIndex
		}
		ad := adapter{index: idx, name: windows.UTF16PtrToString(a.FriendlyName)}
		for d := a.FirstDnsServerAddress; d != nil; d = d.Next {
			if ip := d.Address.IP(); ip != nil {
				ad.dns = append(ad.dns, ip.String())
			}
		}
		out = append(out, ad)
	}
	return out, nil
}

// dnsIsFamily: every server is one of the family filter's, and at least one IPv4 one is there.
func dnsIsFamily(servers []string) bool {
	ok := map[string]bool{}
	for _, s := range append(append([]string{}, familyDNS4...), familyDNS6...) {
		ok[s] = true
	}
	has4 := false
	for _, s := range servers {
		// Link-local "site" addresses Windows lists for IPv6 when none is set.
		if strings.HasPrefix(s, "fec0:0:0:ffff::") {
			continue
		}
		if !ok[s] {
			return false
		}
		if s == familyDNS4[0] || s == familyDNS4[1] {
			has4 = true
		}
	}
	return has4
}

func powershell(cmd string) error {
	c := exec.Command("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", cmd)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
	out, err := c.CombinedOutput()
	if err != nil {
		return fmt.Errorf("%v: %s", err, strings.TrimSpace(string(out)))
	}
	return nil
}

func quoteList(l []string) string {
	q := make([]string, len(l))
	for i, s := range l {
		q[i] = `"` + s + `"`
	}
	return strings.Join(q, ",")
}

// ensureFamilyDNS puts the family filter back on every card that uses something else. Returns what it changed.
func ensureFamilyDNS() ([]string, error) {
	as, err := adapters()
	if err != nil {
		return nil, err
	}
	var changed []string
	var firstErr error
	all := append(append([]string{}, familyDNS4...), familyDNS6...)
	for _, a := range as {
		if dnsIsFamily(a.dns) {
			continue
		}
		err := powershell(fmt.Sprintf("Set-DnsClientServerAddress -InterfaceIndex %d -ServerAddresses (%s)", a.index, quoteList(all)))
		if err != nil {
			// A card without IPv6 refuses the IPv6 servers: IPv4 only then.
			err = powershell(fmt.Sprintf("Set-DnsClientServerAddress -InterfaceIndex %d -ServerAddresses (%s)", a.index, quoteList(familyDNS4)))
		}
		if err != nil {
			if firstErr == nil {
				firstErr = fmt.Errorf("DNS on %s: %v", a.name, err)
			}
			continue
		}
		changed = append(changed, fmt.Sprintf("%s (%s)", a.name, strings.Join(a.dns, ", ")))
	}
	if len(changed) > 0 {
		flushDNS()
	}
	return changed, firstErr
}

// resetDNS gives every card its automatic (DHCP) DNS back.
func resetDNS() {
	as, _ := adapters()
	for _, a := range as {
		powershell(fmt.Sprintf("Set-DnsClientServerAddress -InterfaceIndex %d -ResetServerAddresses", a.index))
	}
	flushDNS()
}

func flushDNS() {
	c := exec.Command("ipconfig.exe", "/flushdns")
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000}
	c.Run()
}

// familyAnswers: the family filter answers a question right now.
func familyAnswers() bool {
	for _, server := range familyDNS4 {
		r := &net.Resolver{PreferGo: true, Dial: func(ctx context.Context, _, _ string) (net.Conn, error) {
			d := net.Dialer{Timeout: 3 * time.Second}
			return d.DialContext(ctx, "udp", server+":53")
		}}
		ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
		_, err := r.LookupHost(ctx, "www.google.com")
		cancel()
		if err == nil {
			return true
		}
	}
	return false
}

// internetUp: something on the internet answers without DNS (a captive Wi-Fi page usually blocks this too).
func internetUp() bool {
	for _, a := range []string{"8.8.8.8:443", "9.9.9.9:443", "208.67.222.222:443"} {
		c, err := net.DialTimeout("tcp", a, 3*time.Second)
		if err == nil {
			c.Close()
			return true
		}
	}
	return false
}
