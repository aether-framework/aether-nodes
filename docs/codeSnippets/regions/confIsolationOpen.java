@NotNull
public static ConfIsolation open(@NotNull final WorkerSpec spec) {
    Objects.requireNonNull(spec, "spec");
    return new ConfIsolation(WorkerPool.builder(spec).minIdle(0).maxWorkers(2).build());
}
