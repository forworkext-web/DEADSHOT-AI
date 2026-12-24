# Engine Forge — production signing and rollback acceptance

The release signer signs the same canonical descriptor bytes as
EngineForgeSignaturePayload.canonicalBytes. It first verifies the artifact
SHA-256, derives the public key from the private key, compares the DER bytes
against the separately pinned trusted public key, signs using RSA/SHA-256,
and self-verifies with OpenSSL.

The manually dispatched release workflow requires these repository secrets:
- DEADSHOT_ENGINE_SIGNING_KEY_ID
- DEADSHOT_ENGINE_SIGNING_PRIVATE_KEY_B64 (base64-encoded PEM private key)
- DEADSHOT_ENGINE_SIGNING_PUBLIC_KEY_DER_B64 (base64-encoded X.509 SPKI DER)

The private key exists only in the ephemeral runner and is never uploaded.
The Android app must pin the matching DER public key under the same key ID
before it can accept this signer. Rotate keys by shipping a trusted public key
in the app before signing with its private counterpart.

Rollback fixes restore the previous registry version if filesystem completion
fails after registry activation. The private-directory adapter removes the
newly promoted version payload during rollback and retains transaction state
until cleanup is attempted. Unit acceptance covers signature verification,
artifact tampering, stage health failure, promotion failure and completion
failure, plus first-install and previous-version rollback.

Production signing is still gated until the owner configures the secrets.
This repository connection cannot read or create repository secrets. This
change does not create or commit a production private key. Process-death
recovery and Infinix HOT 11S acceptance remain separate release gates.
