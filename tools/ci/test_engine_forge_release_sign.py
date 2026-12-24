#!/usr/bin/env python3
import base64, hashlib, importlib.util, shutil, subprocess, tempfile, unittest
from pathlib import Path
MODULE=Path(__file__).resolve().parents[1]/"engine_forge"/"release_sign.py"
SPEC=importlib.util.spec_from_file_location("deadshot_release_sign",MODULE)
signer=importlib.util.module_from_spec(SPEC); assert SPEC and SPEC.loader; SPEC.loader.exec_module(signer)

@unittest.skipUnless(shutil.which("openssl"),"OpenSSL is required")
class EngineForgeSigningTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); root=Path(self.tmp.name)
        self.private=root/"private.pem"; self.public=root/"public.der"; self.artifact=root/"engine.payload"
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(self.private)],check=True,capture_output=True)
        subprocess.run(["openssl","pkey","-in",str(self.private),"-pubout","-outform","DER","-out",str(self.public)],check=True,capture_output=True)
        self.artifact.write_bytes(b"engine fixture")
        self.descriptor={"id":"sample_engine","version":"1.0.0","platform":"android","minSdk":30,
            "supportedAbis":["arm64-v8a"],"capabilities":["sample.run"],
            "sourceUrl":"https://github.com/example/sample-engine","sourceRevision":"a"*40,
            "licenseSpdx":"Apache-2.0","artifactSha256":hashlib.sha256(self.artifact.read_bytes()).hexdigest(),
            "dependencies":[],"permissions":[]}
        self.env={"DEADSHOT_ENGINE_SIGNING_KEY_ID":"release-key-2026",
            "DEADSHOT_ENGINE_SIGNING_PRIVATE_KEY_B64":base64.b64encode(self.private.read_bytes()).decode(),
            "DEADSHOT_ENGINE_SIGNING_PUBLIC_KEY_DER_B64":base64.b64encode(self.public.read_bytes()).decode()}
    def tearDown(self): self.tmp.cleanup()
    def test_signature_self_verifies_and_matches_app_envelope(self):
        envelope,evidence=signer.sign_release(self.descriptor,self.artifact,self.env)
        self.assertEqual("release-key-2026",envelope["keyId"])
        self.assertGreater(len(base64.b64decode(envelope["signatureBase64"])),128)
        self.assertEqual("passed",evidence["openssl_self_verification"])
        self.assertEqual(self.descriptor["artifactSha256"],evidence["artifact_sha256"])
    def test_artifact_tampering_is_rejected(self):
        self.artifact.write_bytes(b"tampered")
        with self.assertRaisesRegex(ValueError,"do not match"): signer.sign_release(self.descriptor,self.artifact,self.env)
    def test_public_private_key_mismatch_is_rejected(self):
        other=self.private.parent/"other.pem"; other_pub=self.private.parent/"other.der"
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(other)],check=True,capture_output=True)
        subprocess.run(["openssl","pkey","-in",str(other),"-pubout","-outform","DER","-out",str(other_pub)],check=True,capture_output=True)
        bad=dict(self.env,DEADSHOT_ENGINE_SIGNING_PUBLIC_KEY_DER_B64=base64.b64encode(other_pub.read_bytes()).decode())
        with self.assertRaisesRegex(ValueError,"does not match"): signer.sign_release(self.descriptor,self.artifact,bad)
    def test_missing_production_secrets_fail_closed(self):
        with self.assertRaisesRegex(ValueError,"secrets are required"): signer.sign_release(self.descriptor,self.artifact,{})

if __name__=="__main__": unittest.main(verbosity=2)
