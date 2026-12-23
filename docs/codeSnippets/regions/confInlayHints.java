@NotNull
@Unmodifiable
static List<InlayHint> values(@NotNull final FeatureContext context,
                              @NotNull final TextRange range) {
    Objects.requireNonNull(range, "range");
    final List<InlayHint> hints = new ArrayList<>();
    for (final ConfViews.Item item : ConfServer.activeItems(context)) {
        context.cancellation().checkCancelled();
        final SyntaxToken value = item instanceof final ConfViews.Entry entry
                ? entry.value() : null;
        final FileRange written = value == null ? null : context.locate(value.span());
        if (written != null && written.file().equals(context.file())
                && range.contains(written.range())
                && !context.text().slice(written.range()).equals(value.text())) {
            hints.add(InlayHint.of(written.range().end(), "= " + value.text())
                    .withPadding(true, false));
        }
    }
    return List.copyOf(hints);
}
