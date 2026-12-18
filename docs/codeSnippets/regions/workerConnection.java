final WorkerSpec spec = WorkerSpec.java()
        .classPath(ClassPath.current())
        .mainClass(EchoWorkerMain.class.getName())
        .build();
try (WorkerConnection connection = WorkerConnection.start(spec, Cancellation.none())) {
    return connection.request(
            "demo/echo", JsonObject.empty(), Duration.ofSeconds(5))
            .get(10, TimeUnit.SECONDS);
}
