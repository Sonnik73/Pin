# Code signing policy

**Status** — Pin is preparing an application to SignPath Foundation. The Windows MSI in [v1.22](https://github.com/Sonnik73/Pin/releases/tag/v1.22) is unsigned. No SignPath approval or endorsement is implied.

## Scope and responsibility

Only the Pin Windows installer built from this repository is in scope. Pin's Android APK uses its own signing key. Third-party components distributed inside the MSI, including the Java runtime, are outside the scope of individual signing requests.

The proposed team for the SignPath program is as follows.

| Role | Member | Responsibility |
| --- | --- | --- |
| Author and committer | [Sonnik73](https://github.com/Sonnik73) | Maintain source code and release scripts. |
| Reviewer | [Sonnik73](https://github.com/Sonnik73) | Review external contributions, including changes to dependencies and build scripts, before merging. |
| Signing approver | [Sonnik73](https://github.com/Sonnik73) | Check the release commit, workflow and artifact, then manually approve or reject each request. |

All team members must use multi-factor authentication on GitHub and SignPath. Contributors outside the team cannot approve signing requests.

## Release process

[GitHub Actions](https://github.com/Sonnik73/Pin/actions/workflows/build.yml) builds Pin on GitHub-hosted Windows runners. The planned SignPath integration accepts only a release build from `main`. The approver must check its origin, product name and version. A failed or rejected signing request must stop publication. The release must contain the verified signed MSI, so update clients can check the final file against GitHub's SHA-256 digest.

The following attribution applies **only to releases signed under the program after approval**.

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/).

## Verify a download

Download the MSI from [Pin releases](https://github.com/Sonnik73/Pin/releases). In PowerShell, substitute the actual file name.

```powershell
Get-FileHash -Algorithm SHA256 .\Pin-X.Y.msi
Get-AuthenticodeSignature .\Pin-X.Y.msi | Format-List Status, SignerCertificate, TimeStamperCertificate
```

Compare the hash with the release asset digest. For a release advertised as Foundation-signed, expect a valid signature and SignPath Foundation as publisher. Stop if the hash or expected publisher differs. A matching hash alone does not establish a publisher's identity.

[Privacy policy](PRIVACY.md) · [Download and uninstall](DOWNLOAD.md) · [SignPath Foundation terms](https://signpath.org/terms)
