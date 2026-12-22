# Security Policy

## Reporting a vulnerability

Please do not publish exploit details, credentials, personal data, or proof-of-concept payloads in public issues.

Use GitHub's **Report a vulnerability** flow in the repository's Security tab when private vulnerability reporting is enabled. If that option is unavailable, contact the repository owner privately through the GitHub profile before sharing technical details.

Include the affected commit, Android version/device class, reproduction steps, observed impact, and any relevant sanitized logs. Remove API keys, access tokens, device identifiers, and private user data from all reports.

## Supported versions

Security fixes are applied to the current `main` branch. Older snapshots and experimental branches are not considered supported release builds unless explicitly announced.

## Secrets and user data

- Never commit API keys, signing keys, passwords, access tokens, or production credentials.
- Keep Gemini/API credentials in the app's encrypted credential store or GitHub Actions secrets as appropriate.
- Do not include user conversation content, local model files, or personal media in bug reports.
- Treat generated documentary research and imported assets as untrusted until their sources and rights are reviewed.
