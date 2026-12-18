@Nullable
private static Hover hover(@NotNull final FeatureContext context, final int offset) {
    Objects.requireNonNull(context, "context");
    final SyntaxToken token = context.syntax().tree().root().tokenAtOffset(offset).preferRight();
    if (token == null || !token.kind().equals(ConfKind.KINDS.kind(ConfKind.KEY))) {
        return null;
    }
    final SyntaxNode parent = token.parent();
    if (parent == null || !parent.kind().equals(ConfKind.KINDS.kind(ConfKind.ENTRY))) {
        return null;
    }
    String sectionName = null;
    for (final Section section : sections(context)) {
        final SyntaxToken name = section.header().name();
        if (name == null) {
            continue;
        }
        for (final ConfViews.Entry entry : section.entries()) {
            context.cancellation().checkCancelled();
            if (entry.syntax().equals(parent)) {
                sectionName = name.text();
                break;
            }
        }
        if (sectionName != null) {
            break;
        }
    }
    if (sectionName == null) {
        return null;
    }
    final ResolvedConfig config = ConfCheck.check(
            context.unit(), context.resolver(), budget(context), Diagnostics.create(), context.cancellation());
    final ResolvedEntry resolved = config.find(ConfigPath.of(sectionName, token.text()));
    if (resolved == null) {
        return null;
    }
    final List<String> lines = resolved.provenance().describe(context.unit().map());
    if (lines.isEmpty()) {
        return null;
    }
    return new Hover(token.range(), Markup.plaintext(String.join("\n", lines)));
}
