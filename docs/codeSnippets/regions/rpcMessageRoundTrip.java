final RpcRequest request = new RpcRequest(RequestId.of(1), "shutdown", null);
final String wire = Json.write(JsonRpcMessages.toJson(request));
final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(wire));
return wire + " -> " + request.equals(decoded.message());
