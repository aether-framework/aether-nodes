# Changelog

All notable changes to Aether Nodes are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and Aether Nodes adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). While the version starts with `0.`, a minor release may
change the API; each such change is listed here with the step you have to take.

## [Unreleased]

### ✨ Added

- Editor support: the language server offers every fix that a diagnostic carries as a code action, without a change to
  your server. None is marked as preferred. `LanguageFeatures.Builder.quickFixes` decides about title, kind, preferred
  mark and "fix all", or hides a fix. A server with its own `textDocument/codeAction` keeps it.
- Editor support: code actions of a language with `LanguageFeatures.Builder.codeActions`. An edit can be computed when
  the user picks the action, may change several files, and is refused once a file has changed since. A file that is not
  open is compared with the disk before an edit of it is sent.
- Editor support: rename with `LanguageFeatures.Builder.rename`, in one file or in several. The language checks the name
  under the caret before the user types and may refuse with a reason and the places that are in the way. The answer has
  every change or none; more than 10,000 replacements are refused (`IdeLimits.withMaxRenameEdits`), and so is a rename
  that reaches a file outside of the workspace. When a file that is not open changed on disk, the user is asked to try
  again. A server with its own `textDocument/rename` keeps it.
- Editor support: inlay hints with `LanguageFeatures.Builder.inlayHints`, small texts such as types and parameter names
  between the characters of a file. The provider works for the visible part only, and can compute a tooltip when the user
  points at a hint. One answer has at most 10,000 hints. The language server asks the editor to load the hints again
  when another file or a setting changed.
  A server with its own `textDocument/inlayHint` keeps it.
- Editor support: `WorkspaceEdit`, `Analysis.codeActions` and `Analysis.resolveCodeAction` for hosts without a
  language server, and `LspRequestContext.documentVersion` for own requests that send edits.
- Editor support: the handler of a request of your own can work with the syntax tree, the settings and the queries of a
  file, as a hover or definition provider does. Call `inFile` on the request context, or on `Analysis` outside a server.
- Editor support: every provider can read the limits of its host with `limits()`.
- Editor support: a `HighlightFilter` next to the token classifier keeps parts of a file free of syntax colours, for
  example a block in another language.
- Editor support: completion. Register a `CompletionProvider` with `LanguageFeatures.Builder.completion`; the language
  server then answers `textDocument/completion` and loads the documentation of an item when it is selected.
- Editor support: a completion item can change other places of its file, for example add an import. The edits come with
  the item, or from `resolve` for an item marked with `CompletionItem.withLazyEdits`.
- Editor support: a completion item can leave the caret inside its text, for example between the parentheses of a
  function. Set the place with `CompletionItem.withCaret`.
- Editor support: signature help shows the parameters of a call while its arguments are written. Register a
  `SignatureHelpProvider` with `LanguageFeatures.Builder.signatureHelp`.
- Editor support: every provider can read the workspace folders with `folders()`. The language server keeps them up to
  date; a host of your own sets them with `WorkspaceChange.Builder.folders`.
- A server that already answers these requests with a route of its own keeps working as long as its language registers
  no provider for them.
- Testing a language: `CpuGrowth` in `aether-nodes-testkit` measures how much more CPU time a larger input takes, so a
  test can tell linear from quadratic work.

### 🐛 Fixed

- Language server: a request about a document that did not change is answered when another document is opened, changed
  or closed at the same time. It failed with "content modified" before, and an editor that does not ask again, such as
  IntelliJ, showed the file without colours until the next edit. If changes keep interrupting the answer, the server
  asks the client to request colours and folding again once they pause. A request that waits for this takes no place
  from other requests.
- Language server: a request that fails or exceeds its deadline after `shutdown` no longer sends a log message. The
  server only answers the requests that are still open then.
- JSON-RPC: asynchronous requests that wait for a free place start in the order in which they arrived. A request that
  waited longer than 50 milliseconds could fall behind later ones.
- Queries: a parallel fan-out whose children read each other in a cycle no longer fails now and then with a
  `QueryCycleException` although the query has a fixpoint or fallback strategy. After eight collisions the children
  run one after the other.
- Processes: on Windows, the result of a killed process no longer arrives while the process still holds its output
  files and its working directory, so both can be deleted at once.
- C builds: debug builds with clang are reproducible as well when the clang package records its command line in the
  debug information, as the LLVM 18 package for Ubuntu does.

## [0.1.0] - 2026-12-18

The first public release: a framework for building compilers, interpreters, preprocessors and language tooling in plain
Java 25. Every module is on Maven Central under `de.splatgames.aether.nodes`; import `aether-nodes-bom` and start with
`aether-nodes-core`.

### ✨ Added

📖 **Reading source text**

- Lexers built from rules or written by hand, with modes, number shapes, escapes and exact token text.
- Recursive-descent parsers in ordinary Java, with operator tables for expressions and recovery after errors.
- Lossless syntax trees with typed views and edits, or values computed without a tree.
- Diagnostics with codes, labels, suggested fixes, lint levels and explanations, rendered for a terminal.
- Positions that survive includes and macro expansions.
- Limits for size, nesting and repetition, so that malformed input ends in a diagnostic.
- `aether-nodes-combinator` (experimental): grammars declared with typed combinators.

🧵 **Preprocessing**

- Includes, conditionals, and object-like and function-like macros, on text or on tokens.
- File access that a policy has to allow.
- Pattern macros and macro hygiene (both experimental).

🧠 **Analysis**

- Pipelines from phases that run once or per unit, also concurrently.
- Scopes, scope graphs, unification and lattices.
- Control-flow graphs, SSA form, dataflow analysis and pass pipelines.
- `aether-nodes-query` (experimental): queries that recompute only what changed.

⚙️ **Running and generating code**

- An interpreter toolkit with limits for steps, call depth and time, and capabilities the host grants.
- Generated source text with source maps and correct literals and names for the target language.
- JVM class files through the class-file API of the JDK, and WebAssembly binary modules with validation.
- C compiled by an installed GCC or Clang, with the messages of the tool mapped back to your source.
- Tasks in isolated worker JVMs with limits for memory, time and output.

🚢 **Shipping a compiler**

- A command-line driver: options, input scanning, separate compilation, a build cache, watch mode, reproducible archives,
  and reports as text, JSON Lines or SARIF.
- A Maven plugin that runs your compiler inside a build, in process or forked.

🖊️ **Editor support**

- Formatting, highlighting, outline, folding, hover, document links, definitions and references.
- A Language Server Protocol 3.17 server over those features, and a client for tests in memory.
- Templates for a VS Code extension and an IntelliJ plugin, in the repository.

🧪 **Testing a language**

- Inline snapshots, golden directories, corpus files, fixtures with marked positions, and invariants for lexers and
  parsers, with an adapter for JUnit.

🧰 **Kits**

- `aether-nodes-kit-lines` for line-oriented formats, `aether-nodes-kit-config` for layered configuration and
  `aether-nodes-kit-jvmsig` for Java-like signatures.

### 📌 Known limits

- The language server sends diagnostics on its own and does not answer pull requests for them. Completion, rename, code
  actions, signature help and inlay hints are not built in; a server can add further methods itself.
- Limits inside one JVM are cooperative and not a sandbox; see [SECURITY.md](SECURITY.md).
- A worker process is not confined by the operating system unless the host wraps its start.

[Unreleased]: https://github.com/aether-framework/aether-nodes/compare/v0.1.0...develop
[0.1.0]: https://github.com/aether-framework/aether-nodes/releases/tag/v0.1.0
