# 🔒 Security Policy

Aether Nodes is a framework for building compilers, interpreters and language tooling. Languages built with it read
source files, follow includes, expand macros and, for scripting languages, execute code written by their users. This
policy says what the framework guarantees in that position, what it does not, and how to report a problem.

This file covers what is particular to Aether Nodes. How Splatgames.de Software handles vulnerabilities in all of its
products is described, bindingly, by the [security policy](https://software.splatgames.de/security/policy/) on our site
([Deutsch](https://software.splatgames.de/de/security/policy/)); where this file and the page differ, the page applies.
Published notices are listed under [Security notices](https://software.splatgames.de/security/), each on its own page
at `https://software.splatgames.de/security/ghsa-<id>/`, and the contact is also given in machine-readable form in
[security.txt](https://software.splatgames.de/.well-known/security.txt).

---

## 📅 Supported versions

| Version | Support status | End of support |
| --- | --- | --- |
| 0.2.x | ✅ Active support | - |
| 0.1.x | ❌ End of life | 2026-12-30 |

You do not need to upgrade before you report: security holes are fixed in older versions too, as long as their line has
not reached its end of life. Bug fixes and all other support are for the supported line only. A line at its end of life
gets no support at all, but a CVE record still names it as affected.

---

## 🚨 Reporting a vulnerability

Report privately, in one of two ways. Do **not** open a public issue: it shows the hole to everyone before a fix exists.

- **GitHub Security Advisories** (the normal way): **Report a vulnerability** in the Security tab of this repository
  opens a private advisory: https://github.com/aether-framework/aether-nodes/security/advisories/new
- **Email:** `security@splatgames.de`, for any product of Splatgames.de Software. To keep it confidential, encrypt it
  (see [Encrypted reports](#-encrypted-reports)).

A useful report names:

- the version or commit and the module involved;
- what you found and what an attacker could do with it;
- the smallest input and code that show it;
- whether the vulnerability is already known to others.

Reports in English or German are welcome.

### 🔐 Encrypted reports

A private advisory on GitHub stays the simplest way. If you write by mail, encrypt your report to the security key:

| | |
| --- | --- |
| Owner | `Splatgames.de Software Security <security@splatgames.de>` |
| Fingerprint | `434C 19CE 0F88 D389 4802  9384 5A84 3365 F071 7052` |
| Download | https://software.splatgames.de/security/keys/splatgames-security.asc, or from [keys.openpgp.org](https://keys.openpgp.org/search?q=434C19CE0F88D389480293845A843365F0717052) |

Before you trust a downloaded key, compare its fingerprint with the one on the
[security policy](https://software.splatgames.de/security/policy/) page. The [release signing key](#-signing-key) only
signs releases and is not meant for encrypting reports.

### ⏱️ Response times

We confirm your report and release a fix within these times, by severity.

| Severity | Acknowledgment | Fix timeline |
| --- | --- | --- |
| Critical (CVSS 9.0-10.0) | 24 hours | 72 hours |
| High (CVSS 7.0-8.9) | 48 hours | 14 days |
| Medium (CVSS 4.0-6.9) | 48 hours | 30 days |
| Low (CVSS 0.1-3.9) | 72 hours | Next release |

### 🤝 Disclosure process

1. You report privately.
2. We confirm within the time above, check the issue and agree on a fix timeline with you.
3. A release closes the hole.
4. We publish an advisory on GitHub. It also appears under [Security notices](https://software.splatgames.de/security/),
   with its CVE ID once one is assigned, and names you as the finder if you want to be named.

We follow coordinated disclosure and do not publish before a fix is available, unless the issue is already public. Our
advisory texts may be freely reused.

---

## 🛡️ Security model

### ✅ What the framework is designed to guarantee

- **Malformed input does not crash the framework.** Lexers, parsers, decoders and preprocessors report problems as
  diagnostics. Nesting depth, parser fuel, include depth, expansion size and evaluation steps are bounded by explicit,
  documented limits.
- **Resource access is denied by default.** File, directory and environment access by language code goes through a
  resolver whose policy starts from nothing allowed.
- **Guest code reaches the host only through capabilities** that the embedding program grants explicitly.

### ⚠️ What the framework does not guarantee

- **In-process execution is not a sandbox.** Resource limits inside the JVM are cooperative: they bound steps, call depth,
  time and language-level allocation, but they cannot hard-bound heap memory or stop a host callback that never returns.
  Code from untrusted sources belongs in a separate process; the process module provides worker processes with heap,
  time and output limits for that purpose. Operating-system confinement of such a process (file system, network) is the
  embedder's responsibility.
- **A language built with Aether Nodes is trusted code.** The framework executes what that language's implementation
  tells it to.

---

## 📦 Supply chain

- The library modules have no third-party runtime dependency other than the JetBrains annotations, which have CLASS
  retention. `aether-nodes-testkit-junit` adds the JUnit API, and the Maven plugin runs on the API of Maven.
- Banned libraries are rejected by the build (see [CONTRIBUTING.md](CONTRIBUTING.md)).
- Every file on Maven Central is GPG-signed. The GitHub Release carries a CycloneDX bill of materials and the SHA-256
  sums of every published jar and pom, both signed.
- Dependencies are checked against the National Vulnerability Database every week, and changed ones against GitHub's
  advisories in every pull request.

### 🔑 Signing key

The public key is in [`KEYS`](KEYS) at the root of this repository. It is the release key of the Aether family. It only
signs releases and is not meant for encrypting reports: for that, use the key under
[Encrypted reports](#-encrypted-reports).

| | |
| --- | --- |
| Owner | `Splatgames.de Software CI Release Signing <release@splatgames.de>` |
| Fingerprint | `C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8` |
| Type | RSA 4096, created 2026-01-11, no expiry |

```bash
gpg --keyserver keyserver.ubuntu.com --recv-keys 37B59B93DC756EE8
gpg --verify aether-nodes-core-0.2.0.jar.asc aether-nodes-core-0.2.0.jar
```

Check the fingerprint against a source that is not this repository, such as the keyserver: whoever could replace a file
here could replace `KEYS` as well. A jar on Maven Central that claims to be an official release and does not verify
**must not be trusted**.

---

## 🎯 In scope

- Input that makes a framework component throw, hang, exhaust the stack or ignore a documented limit.
- A way for guest code to reach the host without a granted capability.
- A resolver policy that allows access it documents as denied.
- A worker process that escapes the limits the process module documents.

## 🚧 Out of scope

- Behavior of a language implementation that its author wrote.
- Hard memory bounds or preemption of host callbacks for in-process evaluation; the model above states they are not
  provided.

---

Thank you for helping keep **Aether Nodes** and the people who rely on it safe. 💜
