@NotNull
static QuickFix present(@NotNull final FeatureContext context,
                        @NotNull final FileDiagnostic diagnostic,
                        @NotNull final Suggestion suggestion) {
    final QuickFix fix = QuickFix.of(suggestion);
    return KitConfigCodes.UNKNOWN_KEY.equals(diagnostic.diagnostic().code())
            ? fix.withTitle("Change to `" + suggestion.edits().getFirst().replacement() + "`")
            : fix;
}
