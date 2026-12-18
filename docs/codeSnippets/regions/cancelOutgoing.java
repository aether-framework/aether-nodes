final CountDownLatch started = new CountDownLatch(1);
final InMemoryTransport.Pair pair = InMemoryTransport.pair();
try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
        .onRequest("index", request -> RpcWork.async(cancellation -> {
            started.countDown();
            while (true) {
                cancellation.checkCancelled();
                Thread.onSpinWait();
            }
        }))
        .build();
     JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
    server.start();
    client.start();
    final OutgoingRequest call = client.request("index", null);
    if (!started.await(5, TimeUnit.SECONDS)) {
        return "the task did not start";
    }
    call.cancel();
    final RpcResponse response = call.finalResponse().get(5, TimeUnit.SECONDS);
    final RpcError error = response.error();
    return call.result().isCancelled() + " " + (error == null ? "no error" : String.valueOf(error.code()));
}
