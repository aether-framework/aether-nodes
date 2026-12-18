final JsonCodec<List<Integer>> codec = JsonCodecs.listOf(JsonCodecs.UINT);
final List<Integer> values = codec.decode(Json.parse("[1, 2, 3]"));
return values + " -> " + codec.encode(values).toJson();
