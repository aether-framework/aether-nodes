final ConfigResolution resolution = config.build().resolve(
        ResolveOptions.defaults(), diagnostics, cancellation);
if (resolution.completion() == ConfigResolution.Completion.CANCELLED) {
    throw CancelledException.shared();
}
final ResolvedConfig resolved = resolution.config();
SCHEMA.validate(resolved, ValidationOptions.exhaustive(), diagnostics, cancellation);
return resolved;
