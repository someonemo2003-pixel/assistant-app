package main

import (
	"os"
	"path/filepath"
)

func envOr(k, def string) string {
	if v := os.Getenv(k); v != "" {
		return v
	}
	return def
}

var (
	programDir = filepath.Join(envOr("ProgramFiles", `C:\Program Files`), "Nova")
	exePath    = filepath.Join(programDir, "nova.exe")
	dataDir    = filepath.Join(envOr("ProgramData", `C:\ProgramData`), "Nova")
	edgeDir    = filepath.Join(dataDir, "edge")
	hostsPath  = filepath.Join(envOr("SystemRoot", `C:\Windows`), "System32", "drivers", "etc", "hosts")
	usersDir   = filepath.Join(envOr("SystemDrive", "C:")+`\`, "Users")
)

func dataFile(name string) string { return filepath.Join(dataDir, name) }

// writeAtomic writes through a temporary file so a half-written file is never left behind.
func writeAtomic(path string, b []byte) error {
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, b, 0644); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
