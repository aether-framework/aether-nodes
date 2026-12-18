@NotNull
public static @Unmodifiable List<String> explain(@NotNull final ConfigResolution resolution,
        @NotNull final SourceMap sources,
        @NotNull final ConfigPath path
) {
    Objects.requireNonNull(resolution, "resolution");
    Objects.requireNonNull(sources, "sources");
    Objects.requireNonNull(path, "path");
    final ResolvedEntry entry = resolution.config().find(path);
    return entry == null ? List.of() : entry.provenance().describe(sources);
}
