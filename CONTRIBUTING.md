# 🤝 Contributing to Aether Nodes

Thank you for being here. This page is the short version: what you need installed, the one command that has to stay green, and the rules the
build enforces rather than trusting to review.

---

## 🔧 What you need

| | |
| --- | --- |
| JDK | **25 or newer** |
| Maven | **3.9.9 or newer** |
| Gradle | only for `editors/intellij`, which is outside the Maven reactor |
| Node.js | only for `editors/vscode`, which is outside the Maven reactor |
| Python | 3.11, only for the scripts in `build-config/` |

The enforcer checks the JDK and Maven and stops the build on an older version. It does not check the other tools.

---

## 🚀 Getting started

```bash
git clone https://github.com/aether-framework/aether-nodes.git
cd aether-nodes
mvn -B clean verify
```

That is **the gate**. It runs the enforcer, Checkstyle, the compiler with Error Prone and Aether Style Guard (main and test
sources), every module's tests, the architecture tests and the JavaDoc build that resolves every `{@link}`. A pull request
runs the same command on Linux and Windows.

While you work, run less:

| What you changed | What to run |
| --- | --- |
| Code in one module | `mvn -B -pl <module> -am verify` |
| Imports or formatting | `mvn -B validate` |
| Anything, before you push | `mvn -B clean verify` |

---

## 📏 Rules the build enforces

These are not style preferences. Each has a test, a compiler check or a plugin that fails the build, and working around
one is never the right fix.

1. **No `module-info.java` anywhere.** Aether Nodes is a class-path library. Consumers who use the module path get a
   stable `Automatic-Module-Name` from each jar manifest.
2. **Bytecode goes through `java.lang.classfile` and nothing else.** ASM, Javassist, Byte Buddy and cglib are banned as
   dependencies in every module, tests included.
3. **Banned dependencies:** jqwik, LSP4J, Truffle and the GraalVM SDK, Gson, Jackson, Guava, Lombok, Mockito and other
   mocking libraries, logging frameworks, reflective command-line frameworks. A new dependency of any kind needs a
   stated reason and the maintainer's approval.
4. **No preview or incubator features.** A class file compiled with `--enable-preview` does not load for consumers who
   do not pass the same flag.
5. **Code style is checked by the compiler.** Aether Style Guard requires `this.` on every instance field access,
   `final` on parameters, `@NotNull`/`@Nullable` (JetBrains annotations) on every reference parameter and return, and
   complete JavaDoc tags.
6. **Dependencies between modules point one way**, and public signatures never expose types from `internal` packages.
   The architecture tests read the sources to check this; a `{@link}` across a module boundary is fully qualified
   instead of importing the type.
7. **Malformed input never throws.** Parsers, lexers and decoders return results with diagnostics; exceptions signal
   API misuse or a broken internal contract.

---

## 📝 Documentation is part of the change

- Every type, field, constructor and method carries JavaDoc, whatever its visibility. Types carry `@author` and
  `@since`; members never carry `@since` unless they were added after their type. `@param`, `@return` and `@throws`
  are never missing.
- Public API is documented as a specification: constraints, failure modes and their diagnostic codes, defaults, null
  behavior, ordering, thread safety, and a compiled example where the shape is easy to get wrong.
- Examples in JavaDoc come from compiled sources in `aether-nodes-examples`.
- A change people notice gets an entry under `Unreleased` in [CHANGELOG.md](CHANGELOG.md).

One rule governs all documentation: **the past is not evidence.** Do not establish what the code does from commit
messages, older revisions or a deleted document. The current source is the only source of truth. Where behavior is not
visible in it, measure it again or leave it out.

---

## 🌿 Branches

The repository follows Git Flow. `develop` is the default branch and the target of every pull request; `main` holds the
released versions and receives only release and hotfix branches.

| Branch | Starts from | Goes into |
| --- | --- | --- |
| `feature/<name>`, `bugfix/<name>` | `develop` | `develop` |
| `release/<version>` | `develop` | `main`, then back into `develop` |
| `hotfix/<version>` | `main` | `main`, then back into `develop` |

While the version starts with `0.`, a minor release may change the API and a patch release only fixes. The
[release runbook](.github/RELEASING.md) is for maintainers.

### Changes to the public API

The build on GitHub compares the public API with the last release and fails on most changes that break callers, compiled
or in source. Run the same check with

```bash
mvn verify -Papi-compatibility -DskipTests -Djavadoc.skip=true
```

- New types, new methods of classes, new `default` methods of interfaces and new enum constants pass.
- A new abstract method of an interface fails, because it breaks everyone who implements the interface. So does removing
  `@ApiStatus.Experimental` from an abstract method that was already there. Where nobody outside can implement the
  interface (`@ApiStatus.NonExtendable` or sealed), or the break is harmless for another reason, accept it.
- `internal` packages and elements marked `@ApiStatus.Experimental` are not compared.

**The check does not see every break.** The author and the review have to look for these:

- changed type arguments, such as `List<? extends Number>` to `List<Number>` in a parameter, or `Comparable<String>` to
  `Comparable<Integer>` in a supertype;
- an interface that becomes sealed, or a sealed one that permits another type;
- a new enum constant, which breaks an exhaustive `switch`;
- a changed value of a constant, which compiled callers have copied;
- a parameter that changes from `@Nullable` to `@NotNull`;
- a new abstract method marked `@ApiStatus.Experimental` in a stable interface, which still breaks its implementers.

If a break is intended, add it with its reason to the accepted breaks in the profile `api-compatibility` of the parent
POM, and tell users in the changelog what to do.

---

## 🔁 How a change gets in

1. **Open an issue first** for anything larger than a fix.
2. **Write the change and the test that fails without it.** Revert the fix, watch the test fail, put it back.
3. **Document it.**
4. **Run the gate:** `mvn -B clean verify`.
5. **Sign off your commits** (`git commit -s`), certifying the [DCO](DCO).
6. **Open the pull request** and fill in the template.

### Commit messages

A subject line in the imperative that says what the change does, as a sentence. The body explains *why*; the diff
already shows what. If a commit fixes an issue, name it.

```
Keep the label of a diagnostic when its file is included twice.

Fixes #123.

Signed-off-by: Your Name <you@example.com>
```

---

## 🤖 AI-assisted contributions

This project is developed with AI assistance and says so. The rules are about accountability rather than about the
tool: see [AI_USAGE.md](AI_USAGE.md).

---

## 🚫 What a change never does

- Deletes, skips or weakens a test to make a gate pass. If a gate fails for a reason that is not your change, say so
  and stop.
- Changes code to make a comment or a documentation page correct.
- Adds a dependency without a stated reason.

---

## 📢 Need help?

[Open a question issue](https://github.com/aether-framework/aether-nodes/issues/new/choose).

Security problems go to `security@splatgames.de`, never to a public issue. See [SECURITY.md](SECURITY.md).

Everyone taking part is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).
