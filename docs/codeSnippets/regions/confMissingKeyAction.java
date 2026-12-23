@NotNull
@Unmodifiable
static List<CodeAction> addMissingKeys(@NotNull final FeatureContext context,
                                       @NotNull final CodeActionRequest request,
                                       @NotNull final List<FileDiagnostic> diagnostics) {
    Objects.requireNonNull(request, "request");
    final List<FileDiagnostic> missing = diagnostics.stream()
            .filter(found -> KitConfigCodes.MISSING_REQUIRED_KEY.equals(found.diagnostic().code()))
            .toList();
    if (missing.isEmpty()) {
        return List.of();
    }
    final List<CodeAction> actions = new ArrayList<>();
    for (final ConfigPath key : missingKeys(context)) {
        final WorkspaceEdit edit = insertKey(context, key);
        actions.add(CodeAction.of("Add `" + key + "`", CodeActionKind.QUICK_FIX, edit)
                .withSolved(missing));
    }
    return List.copyOf(actions);
}
