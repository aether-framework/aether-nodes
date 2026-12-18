## Summary

What this pull request changes, and why.

## Type of Change

- [ ] Bug fix
- [ ] New feature
- [ ] Breaking change
- [ ] Refactoring
- [ ] Documentation
- [ ] Build / CI

## Related Issues

Closes #...

## Verification

- [ ] `mvn -B clean verify` passes (enforcer, Checkstyle, Error Prone with Aether Style Guard, tests, architecture
      tests, JavaDoc)
- [ ] Tests were added or updated for the behavior this changes, and a fix comes with a test that fails without it
- [ ] Every new or changed type, field, constructor and method carries JavaDoc with its tags
- [ ] JavaDoc examples are compiled snippets in `aether-nodes-examples`
- [ ] If `editors/` changed: the editor template build passes

## Project Rules

- [ ] No `module-info.java` was added, and nothing requires the module path or `--add-opens`
- [ ] Bytecode goes through `java.lang.classfile` only
- [ ] No banned or new dependency was added (see CONTRIBUTING.md), or the pull request states why one is needed
- [ ] No preview or incubator feature is used
- [ ] Malformed input produces diagnostics, never an exception

## Breaking Changes

Any breaking change and the migration step a consumer has to take. Write "None" if there is none.

## AI Disclosure

- [ ] This pull request contains AI-generated or AI-assisted content
- If checked, which parts and which tool: ...

See [AI Usage Guidelines](/AI_USAGE.md).

## Checklist

- [ ] The commit messages say what changed and why
- [ ] Commits are signed off (`git commit -s`), per the [DCO](/DCO)
