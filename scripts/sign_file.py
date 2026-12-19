#!/usr/bin/env python3
"""Signs one file with the modules key (ECDSA P-256 / SHA-256, DER, base64), the way sign_modules.py signs index.json.

Used for the Windows build: Nova Guard installs an update only if nova-windows.exe.sig checks out.
Usage: NOVA_MODULES_KEY=... python3 scripts/sign_file.py FILE  (writes FILE.sig)
"""
import base64, os, sys
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

path = sys.argv[1]
key = serialization.load_pem_private_key(os.environ["NOVA_MODULES_KEY"].encode(), password=None)
sig = key.sign(open(path, "rb").read(), ec.ECDSA(hashes.SHA256()))
open(path + ".sig", "w").write(base64.b64encode(sig).decode())
print(f"signed {path}")
