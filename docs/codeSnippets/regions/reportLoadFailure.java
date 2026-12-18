final Diagnostics diagnostics = Diagnostics.create();
final SourceMap sources = SourceMap.create();
final LoadResult result = SourceLoader.strict().load(file);
switch (result) {
    case LoadResult.Loaded loaded -> {
        SourceReports.loaded(diagnostics, loaded, null);
        sources.addRoot(loaded.text(), ResourceId.file(file));
    }
    case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
}
return diagnostics.finish().all().stream()
        .map(diagnostic -> diagnostic.message().toPlainString())
        .toList();
