"""Compare an unsigned Alarmin release build to the original signed file."""
from hashlib import sha256
from pathlib import Path
from sys import argv
from zipfile import ZipFile

SIGNED = "6a722f4d7af58588463f26006bde357adfdf8be5c2f2c04f81730fa0be2fb9b8"
V1 = {"META-INF/MANIFEST.MF", "META-INF/OMRADE-R.SF", "META-INF/OMRADE-R.RSA"}


def payload(path, signed):
    with ZipFile(path) as apk:
        names = apk.namelist()
        if len(set(names)) != len(names) or apk.testzip():
            raise SystemExit("Duplicate ZIP entries or invalid CRC")
        if signed and not V1.issubset(names):
            raise SystemExit("Reference signature files missing")
        return {n: sha256(apk.read(n)).digest() for n in names if not (signed and n in V1)}


if __name__ == "__main__":
    if len(argv) != 3:
        raise SystemExit("Usage: Compare-Payload.py UNSIGNED SIGNED")
    if sha256(Path(argv[2]).read_bytes()).hexdigest() != SIGNED:
        raise SystemExit("Wrong reference APK")
    ref = payload(argv[2], True)
    new = payload(argv[1], False)
    changed = sorted(k for k in set(ref) | set(new) if ref.get(k) != new.get(k))
    if changed or len(ref) != 410:
        raise SystemExit("Payload mismatch " + str(changed))
    print("PASS 410 matching entries. Check the signature separately with apksigner.")
