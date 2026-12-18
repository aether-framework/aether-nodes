final DecodedMessage decoded = JsonRpcMessages.fromJson(
        Json.parse("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":42}"));
final RpcResponse reply = decoded.reply();
return reply == null ? "no reply" : Json.write(JsonRpcMessages.toJson(reply));
