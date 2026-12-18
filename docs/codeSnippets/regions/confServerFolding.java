@NotNull
@Unmodifiable
private static List<FoldingRange> folding(@NotNull final FeatureContext context) {
    Objects.requireNonNull(context, "context");
    final List<FoldingRange> result = new ArrayList<>();
    for (final Section section : sections(context)) {
        context.cancellation().checkCancelled();
        if (section.entries().isEmpty()) {
            continue;
        }
        final TextRange headerRange = rangeOf(section.header().syntax());
        final TextRange lastEntryRange = rangeOf(section.entries().getLast().syntax());
        if (headerRange != null && lastEntryRange != null) {
            result.add(new FoldingRange(
                    headerRange.end(), lastEntryRange.end(), FoldingKind.REGION, null));
        }
    }
    return List.copyOf(result);
}
