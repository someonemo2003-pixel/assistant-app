package main

// Status is written by the service to status.json and shown by "nova.exe status".
type Status struct {
	Version          string   `json:"version"`
	At               int64    `json:"at"`
	BlocklistVersion string   `json:"blocklist_version"`
	Sites            int      `json:"sites"`
	HostsOK          bool     `json:"hosts_ok"`
	DNS              string   `json:"dns"`
	ExtensionVersion string   `json:"extension_version"`
	EdgeProfiles     []string `json:"edge_profiles"`
	EdgeLocked       bool     `json:"edge_locked"`
	LastSync         int64    `json:"last_sync"`
	LastUpdateCheck  int64    `json:"last_update_check"`
	UninstallAt      int64    `json:"uninstall_at"`
	Errors           []string `json:"errors"`
}
