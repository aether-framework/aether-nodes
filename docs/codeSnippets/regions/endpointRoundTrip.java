final InMemoryTransport.Pair pair = InMemoryTransport.pair();
try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
        .onRequest("greet", request -> {
            final List<String> names = request.params(JsonCodecs.listOf(JsonCodecs.STRING));
            return RpcWork.result(new JsonString("hello " + String.join(" and ", names)));
        })
        .build();
     JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
    server.start();
    client.start();
    final JsonValue params = JsonCodecs.listOf(JsonCodecs.STRING).encode(List.of("Ada", "Grace"));
    final JsonValue greeting = client.request("greet", params).result().get(5, TimeUnit.SECONDS);
    return Json.write(greeting);
}
