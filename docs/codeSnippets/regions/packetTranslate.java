@Nullable
static Translation translate(@NotNull final SourceUnit unit, @NotNull final String unitPath,
                             @NotNull final String basePackage, @NotNull final Diagnostics diagnostics,
                             @NotNull final Cancellation cancellation) {
    final ParseResult<List<Layout>> parsed = LANGUAGE.parseValue(
            unit, diagnostics, cancellation, PacketParser::new, PacketParser::file);
    final String holder = PacketJava.holderName(unitPath);
    final PipelineResult<Resolved> analyzed = PacketAnalysis.analyze(
            Objects.requireNonNullElse(parsed.value(), List.of()),
            holder,
            diagnostics,
            cancellation);
    if (analyzed.status() == PipelineStatus.STOPPED_ON_ERRORS) {
        return null;
    }
    final Resolved resolved = analyzed.outputOrThrow();
    if (diagnostics.hasErrors()) {
        return null;
    }
    final String packageName = PacketJava.packageName(basePackage, unitPath);
    return new Translation(packageName, holder, resolved, PacketJava.emit(packageName, holder, resolved));
}
