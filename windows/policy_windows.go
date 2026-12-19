package main

import (
	"fmt"
	"strconv"

	"golang.org/x/sys/windows/registry"
)

const (
	edgePolicy    = `SOFTWARE\Policies\Microsoft\Edge`
	chromePolicy  = `SOFTWARE\Policies\Google\Chrome`
	firefoxPolicy = `SOFTWARE\Policies\Mozilla\Firefox`
	netPolicy     = `SOFTWARE\Policies\Microsoft\Windows\Network Connections`
	dnsPolicy     = `SOFTWARE\Policies\Microsoft\Windows NT\DNSClient`
)

func openKey(path string) (registry.Key, error) {
	k, _, err := registry.CreateKey(registry.LOCAL_MACHINE, path, registry.ALL_ACCESS)
	return k, err
}

func ensureDWORD(path, name string, v uint32) error {
	k, err := openKey(path)
	if err != nil {
		return err
	}
	defer k.Close()
	if cur, _, err := k.GetIntegerValue(name); err == nil && cur == uint64(v) {
		return nil
	}
	return k.SetDWordValue(name, v)
}

func ensureString(path, name, v string) error {
	k, err := openKey(path)
	if err != nil {
		return err
	}
	defer k.Close()
	if cur, _, err := k.GetStringValue(name); err == nil && cur == v {
		return nil
	}
	return k.SetStringValue(name, v)
}

// ensureList makes a Chromium-style list policy (values "1", "2", ...) hold exactly [values].
func ensureList(path string, values []string) error {
	k, err := openKey(path)
	if err != nil {
		return err
	}
	defer k.Close()
	want := map[string]string{}
	for i, v := range values {
		want[strconv.Itoa(i+1)] = v
	}
	names, _ := k.ReadValueNames(-1)
	for _, n := range names {
		if _, ok := want[n]; !ok {
			k.DeleteValue(n)
		}
	}
	for n, v := range want {
		if cur, _, err := k.GetStringValue(n); err == nil && cur == v {
			continue
		}
		if err := k.SetStringValue(n, v); err != nil {
			return err
		}
	}
	return nil
}

// deleteKey removes a policy key that holds only values (no sub-keys).
func deleteKey(path string) {
	registry.DeleteKey(registry.LOCAL_MACHINE, path)
}

func deleteValue(path, name string) {
	k, err := registry.OpenKey(registry.LOCAL_MACHINE, path, registry.SET_VALUE)
	if err != nil {
		return
	}
	defer k.Close()
	k.DeleteValue(name)
}

// applyPolicies gives the browsers and Windows the rules. With [edgeLocked] (the Nova extension is missing or off in
// some Edge profile) Edge only opens its own pages, so the extension can be put back.
func applyPolicies(domains []string, edgeLocked bool) []error {
	var errs []error
	add := func(err error) {
		if err != nil {
			errs = append(errs, err)
		}
	}
	// Edge
	add(ensureString(edgePolicy, "DnsOverHttpsMode", "off"))
	add(ensureDWORD(edgePolicy, "InPrivateModeAvailability", 1))
	add(ensureDWORD(edgePolicy, "BrowserGuestModeEnabled", 0))
	add(ensureDWORD(edgePolicy, "BrowserAddProfileEnabled", 0))
	add(ensureDWORD(edgePolicy, "ExtensionDeveloperModeSettings", 0)) // 0 = allowed (the extension is loaded unpacked)
	if edgeLocked {
		add(ensureList(edgePolicy+`\URLBlocklist`, append([]string{"*"}, domains...)))
		add(ensureList(edgePolicy+`\URLAllowlist`, []string{"edge://*", "extension://*", "chrome-extension://*"}))
	} else {
		add(ensureList(edgePolicy+`\URLBlocklist`, domains))
		deleteKey(edgePolicy + `\URLAllowlist`) // an allow list would beat the block list
	}
	// Chrome
	add(ensureString(chromePolicy, "DnsOverHttpsMode", "off"))
	add(ensureList(chromePolicy+`\URLBlocklist`, domains))
	deleteKey(chromePolicy + `\URLAllowlist`)
	// Firefox
	add(ensureDWORD(firefoxPolicy+`\DNSOverHTTPS`, "Enabled", 0))
	add(ensureDWORD(firefoxPolicy+`\DNSOverHTTPS`, "Locked", 1))
	var ff []string
	for _, d := range domains {
		ff = append(ff, "*://"+d+"/*", "*://*."+d+"/*")
	}
	add(ensureList(firefoxPolicy+`\WebsiteFilter\Block`, ff))
	// Windows: no DNS-over-HTTPS of its own, and the network cards' DNS settings closed (admins too).
	add(ensureDWORD(dnsPolicy, "DoHPolicy", 1))
	add(ensureDWORD(netPolicy, "NC_EnableAdminProhibits", 1))
	add(ensureDWORD(netPolicy, "NC_LanChangeProperties", 0))
	add(ensureDWORD(netPolicy, "NC_AllowAdvancedTCPIPConfig", 0))
	if len(errs) > 0 {
		return []error{fmt.Errorf("policies: %v", errs[0])}
	}
	return nil
}

// removePolicies takes back everything applyPolicies set.
func removePolicies() {
	for _, n := range []string{"DnsOverHttpsMode", "InPrivateModeAvailability", "BrowserGuestModeEnabled", "BrowserAddProfileEnabled", "ExtensionDeveloperModeSettings"} {
		deleteValue(edgePolicy, n)
	}
	deleteKey(edgePolicy + `\URLBlocklist`)
	deleteKey(edgePolicy + `\URLAllowlist`)
	deleteValue(chromePolicy, "DnsOverHttpsMode")
	deleteKey(chromePolicy + `\URLBlocklist`)
	deleteKey(firefoxPolicy + `\DNSOverHTTPS`)
	deleteKey(firefoxPolicy + `\WebsiteFilter\Block`)
	deleteKey(firefoxPolicy + `\WebsiteFilter`)
	deleteValue(dnsPolicy, "DoHPolicy")
	for _, n := range []string{"NC_EnableAdminProhibits", "NC_LanChangeProperties", "NC_AllowAdvancedTCPIPConfig"} {
		deleteValue(netPolicy, n)
	}
}
