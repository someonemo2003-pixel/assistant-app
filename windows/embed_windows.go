package main

import (
	"embed"
	"io/fs"
	"os"
	"path/filepath"
)

// Copies made by build.sh, so a new install works even before the first download.
//
//go:embed embedded/blocklist.js
var embeddedBlocklist []byte

//go:embed embedded/edge
var embeddedEdge embed.FS

// seedExtension writes the built-in copy of the extension when there's none on disk yet.
func seedExtension() error {
	if _, err := os.Stat(filepath.Join(edgeDir, "manifest.json")); err == nil {
		return nil
	}
	if err := os.MkdirAll(edgeDir, 0755); err != nil {
		return err
	}
	entries, err := fs.ReadDir(embeddedEdge, "embedded/edge")
	if err != nil {
		return err
	}
	for _, e := range entries {
		if e.IsDir() {
			continue
		}
		b, err := embeddedEdge.ReadFile("embedded/edge/" + e.Name())
		if err != nil {
			return err
		}
		if e.Name() == "manifest.json" {
			if b, err = laptopManifest(b); err != nil {
				return err
			}
		}
		if err := writeAtomic(filepath.Join(edgeDir, e.Name()), b); err != nil {
			return err
		}
	}
	return nil
}
