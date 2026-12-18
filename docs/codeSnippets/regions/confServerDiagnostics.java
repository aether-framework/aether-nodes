private static void diagnostics(@NotNull final FeatureContext context,
                                @NotNull final Diagnostics diagnostics) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(diagnostics, "diagnostics");
    ConfCheck.check(context.unit(), context.resolver(), budget(context), diagnostics, context.cancellation());
}
