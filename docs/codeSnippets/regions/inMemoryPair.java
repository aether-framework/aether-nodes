final InMemoryTransport.Pair pair = InMemoryTransport.pair();
try (MessageTransport left = pair.left(); MessageTransport right = pair.right()) {
    left.send("{\"jsonrpc\":\"2.0\",\"method\":\"exit\"}".getBytes(StandardCharsets.UTF_8));
    left.close();
    final byte[] received = Objects.requireNonNull(right.receive(), "received");
    final String first = new String(received, StandardCharsets.UTF_8);
    final String second = right.receive() == null ? "end of stream" : "another message";
    return first + " then " + second;
}
