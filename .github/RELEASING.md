# 🚢 Release runbook

The steps that turn `develop` into artifacts on Maven Central and a release on GitHub. The
[release workflow](workflows/release.yml) does the building, signing and uploading; a maintainer decides twice, with the
tag and in the Central Portal.

---

## What the repository needs

| Secret | What it is |
| --- | --- |
| `CENTRAL_USERNAME`, `CENTRAL_TOKEN` | The two halves of a Central Portal user token |
| `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE` | The release signing key, armored, and its passphrase; see [SECURITY.md](../SECURITY.md) |

The workflow uses the environment `maven-central`; a required reviewer there adds one more stop before the upload. The
private half of the signing key never enters this repository.

---

## 1. Prepare the release branch

```bash
git switch -c release/0.2.0 develop
git grep -lz '0\.2\.0-SNAPSHOT' -- 'pom.xml' '*/pom.xml' | xargs -0 sed -i 's/0\.2\.0-SNAPSHOT/0.2.0/'
```

- That is the version of every module and of its parent; `git grep SNAPSHOT -- '*pom.xml'` finds nothing afterwards.
- Move the `Unreleased` entries of [CHANGELOG.md](../CHANGELOG.md) under `## [0.2.0] - <date of the release>`, and update
  the links at its end.
- Update the version in the installation blocks of the [README](../README.md), and the supported versions in
  [SECURITY.md](../SECURITY.md) when the minor version changes.
- Every break listed as accepted in the profile `api-compatibility` of the parent POM has its entry in the changelog.

## 2. Rehearse

Push the branch and start the **Release** workflow on it by hand with `dry_run` on. It runs the whole gate, builds the
signed bundle, compares it with the list of published artifacts and publishes nothing. The release files are attached to
the run.

## 3. Tag

Merge the release branch into `main` with a pull request, then:

```bash
git switch main && git pull
git tag -a v0.2.0 -m "Aether Nodes 0.2.0"
git push origin v0.2.0
```

The workflow refuses a tag that differs from the poms, a `SNAPSHOT` in any pom and a version without a changelog section.
Then it verifies, signs, uploads and creates the GitHub Release.

## 4. Publish on Maven Central

The upload stops at [central.sonatype.com](https://central.sonatype.com/publishing/deployments) as a validated deployment.
Check that it lists the 24 artifacts and press **Publish**. This cannot be undone. Maven Central shows the version after
some minutes.

## 5. Open the next version

Merge `main` back into `develop` and set the next `-SNAPSHOT` version there. In the parent POM, set
`aether.api.baseline.version` to the version just released and empty the list of accepted breaks in the profile
`api-compatibility`: from then on the API is compared with that release.

---

## If something goes wrong

| Situation | What to do |
| --- | --- |
| The run fails before the upload | Nothing was published. Delete the tag, fix the cause on the release branch, tag again |
| The Portal rejects the bundle | Read its validation report in the log of the run; drop the deployment in the Portal and start again |
| The upload worked, the GitHub Release did not | Run only the failed job again |
| The wrong thing was published | A version on Maven Central cannot be removed. Publish the fix as the next patch version and say so in the changelog |
| The signing key has to be replaced | Change `KEYS` and the fingerprint in SECURITY.md in the same commit |
