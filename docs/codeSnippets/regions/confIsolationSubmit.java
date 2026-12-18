@NotNull
public CompletableFuture<IsolationResult<JsonValue>> submit(@NotNull final SourceUnit script,
        @NotNull final JsonObject bindings,
        @NotNull final IsolationBudget budget,
        @NotNull final Consumer<? super String> log,
        @NotNull final SourceMap sources,
        @NotNull final Cancellation cancellation) {
    Objects.requireNonNull(script, "script");
    Objects.requireNonNull(bindings, "bindings");
    Objects.requireNonNull(budget, "budget");
    Objects.requireNonNull(log, "log");
    Objects.requireNonNull(sources, "sources");
    Objects.requireNonNull(cancellation, "cancellation");
    return this.pool.submit(
            ConfScriptTask.class,
            bindings,
            TaskOptions.defaults()
                    .withSource(ConfScriptTask.SOURCE_KEY, script)
                    .withBudget(budget)
                    .withLog(log)
                    .withCodes(ConfScripts.LANGUAGE.codes()),
            sources,
            cancellation);
}
