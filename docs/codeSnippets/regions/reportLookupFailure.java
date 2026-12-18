final Diagnostics diagnostics = Diagnostics.create();
final ResourceLookup lookup = resolver.resolve(request, null);
if (!(lookup instanceof ResourceLookup.Found)) {
    SourceReports.lookupFailed(diagnostics, lookup, request, null);
}
return diagnostics.finish().all().stream()
        .map(diagnostic -> diagnostic.message().toPlainString())
        .toList();
