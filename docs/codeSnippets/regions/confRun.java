public static int run(@NotNull final Path file, @NotNull final Appendable err) throws IOException {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(err, "err");
    final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
    final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
    switch (ConfLanguage.LANGUAGE.loader().load(file)) {
        case LoadResult.Loaded loaded -> check(
                sources.addRoot(loaded.text(), ResourceId.file(file)),
                ResourceResolvers.snapshot(ResourceResolvers.directory(
                        Objects.requireNonNull(file.toAbsolutePath().getParent()))),
                Budget.defaults(),
                diagnostics,
                Cancellation.NONE);
        case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
    }
    final DiagnosticList result = diagnostics.finish();
    ConfLanguage.LANGUAGE.render(result, sources, err);
    return result.hasErrors() ? 1 : 0;
}
