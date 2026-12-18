final JsonCodec<Point> codec = new JsonCodec<>() {
    @NotNull
    @Override
    public JsonValue encode(@NotNull final Point value) {
        Objects.requireNonNull(value, "value");
        return JsonObject.builder()
                .put("x", value.x())
                .put("y", value.y())
                .build();
    }

    @NotNull
    @Override
    public Point decode(@NotNull final JsonValue json) {
        Objects.requireNonNull(json, "json");
        if (!(json instanceof JsonObject object)) {
            throw new JsonDecodeException("expected an object");
        }
        return new Point(coordinate(object, "x"), coordinate(object, "y"));
    }

    private int coordinate(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.require(name);
        if (!(value instanceof JsonNumber number)) {
            throw new JsonDecodeException("expected a number").within(name);
        }
        try {
            return number.intValueExact();
        } catch (final ArithmeticException exception) {
            throw new JsonDecodeException("expected a 32-bit integer").within(name);
        }
    }
};
final Point point = codec.decode(codec.encode(new Point(2, 3)));
final JsonWriter writer = JsonWriter.compact();
codec.write(writer, point);
return point.x() + "," + point.y() + " -> " + writer.toJson();
