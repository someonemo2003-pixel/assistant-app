#!/usr/bin/env python3
"""Builds the signed module list for Nova.

Reads modules/<id>/{manifest.json, main.js, ...}, writes dist/ with each module's files, index.json (id, version,
SHA-256 of every file) and index.sig (ECDSA P-256 / SHA-256 over index.json, base64). Nova installs nothing that
isn't in a correctly signed index. The private key comes from the NOVA_MODULES_KEY environment variable (PEM).
"""
import base64, hashlib, json, os, re, shutil, sys
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

SRC, OUT = "modules", "dist"
ID = re.compile(r"^[a-z][a-z0-9_-]{1,40}$")
FILE = re.compile(r"^[a-zA-Z0-9_.-]{1,60}$")


def main():
    key = serialization.load_pem_private_key(os.environ["NOVA_MODULES_KEY"].encode(), password=None)
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(OUT)
    modules = []
    for mid in sorted(os.listdir(SRC)):
        d = os.path.join(SRC, mid)
        if not os.path.isdir(d):
            continue
        manifest = json.load(open(os.path.join(d, "manifest.json"), encoding="utf-8"))
        if manifest.get("id") != mid or not ID.match(mid):
            sys.exit(f"{mid}: folder name must equal manifest id")
        if not os.path.exists(os.path.join(d, "main.js")):
            sys.exit(f"{mid}: main.js missing")
        os.makedirs(os.path.join(OUT, mid))
        files = {}
        for name in sorted(os.listdir(d)):
            p = os.path.join(d, name)
            if not os.path.isfile(p) or name.startswith(".") or not FILE.match(name) or name.lower() == "readme.md":
                continue
            data = open(p, "rb").read()
            files[name] = hashlib.sha256(data).hexdigest()
            open(os.path.join(OUT, mid, name), "wb").write(data)
        modules.append({"id": mid, "version": str(manifest.get("version", "0")), "name": manifest.get("name", mid), "files": files})
        print(f"  {mid} {manifest.get('version')}: {', '.join(files)}")
    doc = {"api": 1, "modules": modules}
    # The Edge extension's source, so Nova can update it without a new APK.
    ext = "extensions/edge"
    if os.path.isdir(ext):
        man = json.load(open(os.path.join(ext, "manifest.json"), encoding="utf-8"))
        os.makedirs(os.path.join(OUT, "_edge"))
        files = {}
        for name in sorted(os.listdir(ext)):
            p = os.path.join(ext, name)
            if not os.path.isfile(p) or name.startswith(".") or not FILE.match(name) or name.lower() == "readme.md":
                continue
            data = open(p, "rb").read()
            files[name] = hashlib.sha256(data).hexdigest()
            open(os.path.join(OUT, "_edge", name), "wb").write(data)
        doc["extension"] = {"id": "edge", "version": str(man.get("version", "0")), "files": files}
        print(f"  edge extension {man.get('version')}: {len(files)} files")
    index = json.dumps(doc, ensure_ascii=False, indent=1).encode("utf-8")
    sig = key.sign(index, ec.ECDSA(hashes.SHA256()))
    open(os.path.join(OUT, "index.json"), "wb").write(index)
    open(os.path.join(OUT, "index.sig"), "w").write(base64.b64encode(sig).decode())
    print(f"signed {len(modules)} modules")


if __name__ == "__main__":
    main()
