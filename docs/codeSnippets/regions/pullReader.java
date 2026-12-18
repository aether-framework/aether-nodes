final JsonReader reader = JsonReader.of("[1,2,3]");
int sum = 0;
while (true) {
    final JsonToken token = reader.next();
    if (token == JsonToken.NUMBER) {
        sum += reader.numberValue().intValueExact();
    } else if (token == JsonToken.ERROR) {
        return reader.error().toString();
    } else if (token == JsonToken.END) {
        return Integer.toString(sum);
    }
}
