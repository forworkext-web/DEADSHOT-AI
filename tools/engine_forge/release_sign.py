#!/usr/bin/env python3
"""Fail-closed RSA release signer matching EngineForgeSignaturePayload."""
from __future__ import annotations
import argparse, base64, hashlib, json, os, re, subprocess, tempfile
from pathlib import Path

def utf16_length(value: str) -> int:
    return len(value.encode("utf-16-le")) // 2

def canonical_payload(d: dict) -> bytes:
    required = ("id", "version", "platform", "minSdk", "sourceUrl", "sourceRevision",
                "licenseSpdx", "artifactSha256")
    missing = [key for key in required if key not in d]
    if missing: raise ValueError("descriptor missing: " + ", ".join(missing))
    if not isinstance(d["minSdk"], int) or isinstance(d["minSdk"], bool):
        raise ValueError("minSdk must be an integer")
    if not re.fullmatch(r"[0-9a-fA-F]{40}", str(d["sourceRevision"])):
        raise ValueError("sourceRevision must be a full immutable 40-character Git commit SHA")
    fields = [
        ("engine_id", str(d["id"])), ("version", str(d["version"])),
        ("platform", str(d["platform"])), ("min_sdk", str(d["minSdk"])),
        ("source_url", str(d["sourceUrl"])),
        ("source_revision", str(d["sourceRevision"]).lower()),
        ("license_spdx", str(d["licenseSpdx"])),
        ("artifact_sha256", str(d["artifactSha256"]).lower())
    ]
    for key, label in (("supportedAbis","abi"),("capabilities","capability"),
                       ("dependencies","dependency"),("permissions","permission")):
        values = d.get(key, [])
        if not isinstance(values, list) or any(not isinstance(x,str) for x in values):
            raise ValueError(f"{key} must be an array of strings")
        if len(values) != len(set(values)): raise ValueError(f"{key} contains duplicates")
        fields.extend((label, value) for value in sorted(values))
    return "".join(f"{k}={utf16_length(v)}:{v}\n" for k,v in fields).encode("utf-8")

def openssl(args: list[str]) -> bytes:
    # Do not forward the release private-key environment variables to child processes.
    clean_env = {
        "PATH": os.environ.get("PATH", ""),
        "LANG": os.environ.get("LANG", "C.UTF-8"),
        "LC_ALL": os.environ.get("LC_ALL", "C.UTF-8"),
    }
    p = subprocess.run(["openssl", *args], capture_output=True, env=clean_env)
    if p.returncode: raise RuntimeError("OpenSSL failed: " + p.stderr.decode("utf-8","replace")[-3000:])
    return p.stdout

def sign_release(descriptor: dict, artifact: Path, env: dict[str,str] | None = None) -> tuple[dict,dict]:
    env = os.environ if env is None else env
    key_id = env.get("DEADSHOT_ENGINE_SIGNING_KEY_ID","")
    private_b64 = env.get("DEADSHOT_ENGINE_SIGNING_PRIVATE_KEY_B64","")
    public_b64 = env.get("DEADSHOT_ENGINE_SIGNING_PUBLIC_KEY_DER_B64","")
    # Report missing key material before validating the key ID: an unconfigured
    # release environment must fail closed with one actionable setup diagnosis.
    if not private_b64 or not public_b64: raise ValueError("production signing secrets are required")
    if not re.fullmatch(r"[A-Za-z0-9._-]{1,80}", key_id): raise ValueError("signing key ID is missing or invalid")
    if not artifact.is_file() or artifact.is_symlink(): raise ValueError("artifact must be a regular non-symlink file")
    expected = str(descriptor.get("artifactSha256","")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected): raise ValueError("artifactSha256 must be a 64-character SHA-256")
    if artifact.stat().st_size < 1 or artifact.stat().st_size > 500 * 1024 * 1024:
        raise ValueError("artifact is empty or exceeds the 500 MiB release-signing policy")
    digest = hashlib.sha256()
    with artifact.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    artifact_hash = digest.hexdigest()
    if artifact_hash != expected: raise ValueError("artifact bytes do not match descriptor artifactSha256")
    payload = canonical_payload(descriptor)
    try:
        private_bytes = base64.b64decode(private_b64, validate=True)
        public_der = base64.b64decode(public_b64, validate=True)
    except Exception as exc: raise ValueError("signing secrets are not valid base64") from exc
    with tempfile.TemporaryDirectory(prefix="deadshot-engine-sign-") as directory:
        root=Path(directory); private=root/"private.pem"; pubder=root/"public.der"; pubpem=root/"public.pem"
        canonical=root/"descriptor.canonical"; signature_file=root/"descriptor.sig"
        for path,data in ((private,private_bytes),(pubder,public_der),(canonical,payload)):
            path.write_bytes(data); path.chmod(0o600)
        openssl(["pkey","-in",str(private),"-noout"])
        openssl(["pkey","-pubin","-inform","DER","-in",str(pubder),"-out",str(pubpem)])
        derived=openssl(["pkey","-in",str(private),"-pubout","-outform","DER"])
        if derived != public_der: raise ValueError("configured public key does not match private key")
        openssl(["dgst","-sha256","-sign",str(private),"-out",str(signature_file),str(canonical)])
        openssl(["dgst","-sha256","-verify",str(pubpem),"-signature",str(signature_file),str(canonical)])
        signature=signature_file.read_bytes()
    envelope={"keyId":key_id,"signatureBase64":base64.b64encode(signature).decode("ascii")}
    evidence={"schema_version":1,"key_id":key_id,"artifact_sha256":artifact_hash,
        "canonical_payload_sha256":hashlib.sha256(payload).hexdigest(),
        "signature_sha256":hashlib.sha256(signature).hexdigest(),
        "trusted_public_key_sha256":hashlib.sha256(public_der).hexdigest(),
        "signature_algorithm":"SHA256withRSA","openssl_self_verification":"passed"}
    return envelope,evidence

def atomic_json(path: Path, value: dict) -> None:
    path.parent.mkdir(parents=True,exist_ok=True); tmp=path.with_name("."+path.name+".part")
    try: tmp.write_text(json.dumps(value,indent=2,sort_keys=True)+"\n",encoding="utf-8"); tmp.replace(path)
    finally: tmp.unlink(missing_ok=True)

def main() -> int:
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--descriptor",type=Path,required=True); p.add_argument("--artifact",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True); p.add_argument("--evidence",type=Path,required=True)
    a=p.parse_args()
    try:
        d=json.loads(a.descriptor.read_text(encoding="utf-8"))
        if not isinstance(d,dict): raise ValueError("descriptor JSON root must be an object")
        envelope,evidence=sign_release(d,a.artifact)
        atomic_json(a.output,envelope); atomic_json(a.evidence,evidence)
        print(json.dumps({"status":"signed_and_self_verified",**evidence},indent=2)); return 0
    except Exception as exc:
        print(json.dumps({"status":"blocked","error":str(exc)},indent=2)); return 2

if __name__ == "__main__": raise SystemExit(main())
