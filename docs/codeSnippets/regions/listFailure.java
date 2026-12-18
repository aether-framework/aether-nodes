try {
    JsonCodecs.listOf(JsonCodecs.UINT).decode(Json.parse("[0, -1]"));
    return "decoded";
} catch (final JsonDecodeException failure) {
    return failure.getMessage();
}
