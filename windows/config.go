package main

// Nova Guard for Windows: the laptop side of Nova's protection.
// It runs as a Windows service (SYSTEM) and, every minute, puts back:
//   - the shared block list (the same one every phone with Nova gets) in the hosts file and in the browsers' policies,
//   - the family DNS filter on every network card, with the browsers' own "secure DNS" off,
//   - the Nova extension in Edge (Edge only opens its own settings pages while the extension is missing or off).
// It updates the block list and the extension from the signed modules-dist branch, and itself from GitHub Releases.

// version is set at build time (-X main.version=...).
var version = "0.0.0-dev"

const (
	repo         = "someonemo2003-pixel/assistant-app"
	modulesBase  = "https://raw.githubusercontent.com/" + repo + "/modules-dist"
	releasesAPI  = "https://api.github.com/repos/" + repo + "/releases?per_page=30"
	releaseTag   = "win-v" // tags of the Windows releases (the Android app's tags are v...)
	releaseAsset = "nova-windows.exe"

	serviceName        = "NovaGuard"
	serviceDisplayName = "Nova Guard"
	serviceDescription = "حماية نوفا: قايمة الحظر وDNS العيلة وإضافة نوفا في Edge."

	// Custom service controls, sent by "nova.exe uninstall" / "nova.exe cancel-uninstall".
	ctlRequestUninstall = 128
	ctlCancelUninstall  = 129

	// The module signing key (same as the Android app's ModuleSignature.PUBLIC_KEY): ECDSA P-256, X.509 DER, base64.
	modulesPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEmFNBN+6Z+zKbM/v/ReGrv9gXCkWJsHWMOqYeBLYmlmkw6VB4208dPV8L5cyDJF2qGq+uqOsR9kvbyV6ecWB8rA=="

	// Public key put in the laptop copy of the extension's manifest ("key"), so the unpacked extension always has the
	// same id wherever it's loaded from. Only the public half exists; nothing is ever packed with it.
	extensionPublicKey = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA0tj9/QEdnyag5qw9VsPJmDHVS0W6KvKrzXShpDQ1+N6aErgMUrgoh6E3C2K7CxWFboTrVda/9jDsTWoputnvH14Zbmk+dLZy9jPxJm956cPnyKtADioIE8jTP68dzaywCkbeAU2dniyvLnsf0K4RzTTtqx8Sx725ribjbHXzO6GnZ6R3nhZnCWK4MG+axpogB7JiYno7c6Kks4QwuSPnvl/GdaTvqx4PvBR45FmqVA5YujlAYDJgbnaSCnws6AFxNfYDjGdt5uhxz468qEsqip4dcUc0vZJAXGWlMe9f1iV65bXa0JLFWdJGh8wYD3Qmymn4asVB/Pw01PxyDY+MUQIDAQAB"

	// How long "uninstall" waits before it really removes the protection (a cooling-off, like the Telegram bot list).
	uninstallDelayHours = 72
)

// Cloudflare's family filter (no malware, no adult content).
var (
	familyDNS4 = []string{"1.1.1.3", "1.0.0.3"}
	familyDNS6 = []string{"2606:4700:4700::1113", "2606:4700:4700::1003"}
)

// Encrypted-DNS services a browser or app could use to get around the family filter. Blocked in the hosts file.
var dohHosts = []string{
	"dns.google", "dns.google.com", "8888.google", "cloudflare-dns.com", "mozilla.cloudflare-dns.com",
	"chrome.cloudflare-dns.com", "1dot1dot1dot1.cloudflare-dns.com", "one.one.one.one", "dns.quad9.net",
	"dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net", "doh.opendns.com", "doh.familyshield.opendns.com",
	"dns.adguard.com", "dns.adguard-dns.com", "unfiltered.adguard-dns.com", "dns.nextdns.io", "doh.cleanbrowsing.org",
	"dns.controld.com", "freedns.controld.com", "doh.mullvad.net", "dns.mullvad.net", "doh.dns.sb", "dns.switch.ch",
}

// Sub-domains added in the hosts file for every blocked site (hosts has no wildcards; browsers get the whole domain
// from their policies anyway, this is for desktop apps).
var hostPrefixes = []string{"", "www", "m", "mobile", "web", "api", "i", "graph", "l", "touch", "mbasic", "upload", "login", "accounts", "open"}

// Extra hosts the desktop apps of blocked sites use.
var extraHosts = map[string][]string{
	"instagram.com": {"i.instagram.com", "graph.instagram.com", "b.i.instagram.com", "z-p42-instagram.c10r.instagram.com"},
	"tiktok.com":    {"tiktokv.com", "www.tiktokv.com", "api16-normal-c-useast1a.tiktokv.com", "api22-normal-c-useast2a.tiktokv.com", "tiktokcdn.com", "byteoversea.com"},
	"facebook.com":  {"edge-chat.facebook.com", "star.c10r.facebook.com", "b-graph.facebook.com", "z-m-graph.facebook.com"},
	"spotify.com":   {"open.spotify.com", "accounts.spotify.com", "apresolve.spotify.com", "spclient.wg.spotify.com", "audio-ak-spotify-com.akamaized.net"},
	"snapchat.com":  {"app.snapchat.com", "web.snapchat.com", "accounts.snapchat.com"},
	"anghami.com":   {"play.anghami.com", "api.anghami.com", "bus.anghami.com"},
}
