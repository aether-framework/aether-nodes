final boolean systemComplete = read(system, SYSTEM, config, diagnostics, cancellation);
final boolean userComplete = read(user, USER, config, diagnostics, cancellation);
if (!systemComplete || !userComplete) {
    throw CancelledException.shared();
}
return config.build().resolve(
        ResolveOptions.builder().mergePolicy(POLICY).build(), diagnostics, cancellation);
