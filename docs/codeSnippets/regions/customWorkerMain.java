public static final class EchoWorker extends WorkerMain {

    public EchoWorker() {
    }

    @Override
    protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
        endpoint.onRequest("demo/echo", request -> {
            final JsonValue params = request.params();
            return RpcWork.async(
                    cancellation -> params == null ? JsonObject.empty() : params,
                    this.evaluationExecutor());
        });
    }
}
