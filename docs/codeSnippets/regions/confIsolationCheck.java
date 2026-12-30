@Blocking
public int check(@NotNull final Path conf, @NotNull final Path script,
                 @NotNull final Appendable out, @NotNull final Appendable err) throws IOException {
    Objects.requireNonNull(conf, "conf");
    Objects.requireNonNull(script, "script");
    Objects.requireNonNull(out, "out");
    Objects.requireNonNull(err, "err");

    final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
    final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
    final ResolvedConfig resolved;
    switch (ConfLanguage.LANGUAGE.loader().load(conf)) {
        case LoadResult.Loaded loaded -> {
            final Path real = conf.toRealPath();
            resolved = ConfCheck.check(
                    sources.addRoot(loaded.text(), ResourceId.file(real)),
                    ResourceResolvers.snapshot(ResourceResolvers.directory(
                            Objects.requireNonNull(real.getParent()))),
                    Budget.defaults(),
                    diagnostics,
                    Cancellation.NONE);
        }
        case LoadResult.Failed failed -> {
            SourceReports.loadFailed(diagnostics, failed.problem(), null);
            resolved = ResolvedConfig.empty();
        }
    }

    SourceUnit scriptUnit = null;
    switch (ConfLanguage.LANGUAGE.loader().load(script)) {
        case LoadResult.Loaded loaded ->
                scriptUnit = sources.addRoot(loaded.text(), ResourceId.file(script));
        case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
    }
    if (diagnostics.hasErrors()) {
        final DiagnosticList result = diagnostics.finish();
        ConfScripts.LANGUAGE.render(result, sources, err);
        return 1;
    }

    final StringBuffer log = new StringBuffer();
    final CompletableFuture<IsolationResult<JsonValue>> future = this.submit(
            Objects.requireNonNull(scriptUnit),
            bindings(resolved),
            this.pool.spec().limits().budget(),
            log::append,
            sources,
            Cancellation.NONE);
    final IsolationLimits limits = this.pool.spec().limits();
    final Duration calculated = limits.startTimeout()
            .plus(limits.wallTime())
            .plus(limits.cancelGrace().multipliedBy(2L))
            .plusSeconds(10L);
    final Duration bound = calculated.compareTo(MINIMUM_WAIT) < 0 ? MINIMUM_WAIT : calculated;
    final IsolationResult<JsonValue> isolationResult;
    try {
        isolationResult = future.get(bound.toMillis(), TimeUnit.MILLISECONDS);
    } catch (final TimeoutException exception) {
        future.cancel(true);
        err.append("isolated evaluation did not finish\n");
        return 2;
    } catch (final InterruptedException exception) {
        Thread.currentThread().interrupt();
        future.cancel(true);
        return 2;
    } catch (final ExecutionException exception) {
        final Throwable cause = Objects.requireNonNull(exception.getCause());
        err.append("isolated evaluation was rejected: ")
                .append(String.valueOf(cause.getMessage()))
                .append('\n');
        return 2;
    }

    out.append(log);
    if (isolationResult instanceof final IsolationResult.Completed<JsonValue> completed) {
        if (!(completed.value() instanceof final JsonObject object)) {
            throw new IllegalStateException("script task returned a non-object value");
        }
        out.append(ConfScripts.format(ConfScripts.bindings(object)));
    }
    diagnostics.emitAll(isolationResult.toDiagnostics().all());
    final DiagnosticList result = diagnostics.finish();
    ConfScripts.LANGUAGE.render(result, sources, err);
    return exitStatus(isolationResult, result.hasErrors());
}
