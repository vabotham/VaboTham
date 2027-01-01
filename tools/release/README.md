# Release Signing & Integrity

Every published release asset (Windows `.msi`/`.exe`, Linux packages, Android `.apk`) is accompanied by:

- Stable-name alias copies for direct `releases/latest/download/...` links on `vabotham.com/download` (`vabotham-windows-x86_64.msi`/`.exe`, `vabotham-linux-x86_64.deb`/`.rpm`/`.pkg.tar.zst`/`.tar.gz`, `vabotham-android.apk`); aliases are included in the checksum manifest and provenance attestations.
- A versioned filename alongside each alias (`vabotham-<version>-...`) for archival downloads and release notes.

- `SHA256SUMS.txt` — deterministic, `LC_ALL=C` sorted manifest of basenames for every other release asset.
- `SHA256SUMS.txt.minisig` — detached Ed25519 minisign signature over `SHA256SUMS.txt`.
- GitHub build provenance attestations for the release assets and checksum files.

The minisign public key is committed at [`vabotham-minisign.pub`](vabotham-minisign.pub) and mirrored byte-for-byte at `web/site/vabotham-minisign.pub` (`vabotham.com/vabotham-minisign.pub`). The private key is kept only in the protected GitHub `release` environment secret and an offline backup; it is never committed, printed, or placed in build logs. A release must fail closed if the key, signing, verification, or provenance attestation check fails.

## Verify a Release

```bash
minisign -V -m SHA256SUMS.txt -p vabotham-minisign.pub -x SHA256SUMS.txt.minisig
sha256sum -c SHA256SUMS.txt
gh attestation verify <downloaded-file> --repo vabotham/VaboTham
```

On Windows install minisign from its official releases (or `scoop install minisign` / `choco install minisign`), then verify the manifest and compare `Get-FileHash -Algorithm SHA256 <file>` with the matching `SHA256SUMS.txt` entry.

## Publishing Rules

- Use draft-first release publication: upload assets to a draft, verify asset names/checksums/signature/provenance, then publish.
- Never overwrite or `--clobber` published release assets or move an existing release tag; publish a new version/tag instead.
- A failed draft may be deleted and recreated; never delete or mutate a published release.
- Public copy states only the current shipped signing status. Windows installers are currently not Authenticode-signed; minisign and build provenance are the current integrity checks.

## First-Use and Failure Rehearsal

Before the first signed Windows release, rehearse the non-publishing build jobs (`workflow_dispatch` with `create_release=false`) and rehearse signing/failure handling in an isolated test repository or non-public dry run: existing published release/no-overwrite refusal, missing/invalid minisign key, and provenance attestation/verification failure must block publication. Never rehearse by overwriting a published release.

## Minisign Key Compromise / Rotation Runbook

Minisign has no revocation mechanism. If the private key is leaked or suspected compromised, treat it as untrusted immediately and announce a cutoff timestamp/release.

1. **Contain:** pause releases; remove or replace the `MINISIGN_SECRET_KEY` secret in the protected GitHub `release` environment; revoke any CI or deployment credentials exposed alongside it; inspect workflow and release audit logs; record the incident without secret values.
2. **Rotate:** generate a new Ed25519 keypair offline using a pinned minisign version; commit the new `tools/release/vabotham-minisign.pub` and mirror it to `web/site/vabotham-minisign.pub` via PR; store the new private key only in the protected release environment secret and offline backup; never reuse old key material.
3. **Publish & announce:** publish a GitHub Security Advisory and release note plus a `/download` notice stating the old public key/fingerprint is compromised, the exact cutoff time, the new public key/fingerprint and verification command, and that signatures made after the cutoff with the old key are invalid; ask users to re-verify downloads.
4. **Re-sign latest release:** published release assets are immutable. Publish a new patch version/tag signed with the new key (never overwrite existing assets). If compromise could have affected release assets, quarantine or delete the affected release/tag and publish a clean replacement; verify `SHA256SUMS.txt.minisig` with the new public key and confirm the old key is no longer trusted; mark the superseded release notes clearly.
5. **Postmortem:** document the root cause and access/secret control changes privately; update this rotation runbook and rehearse the new-key flow after any rotation exercise.
