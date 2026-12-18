@NotNull
public static final String SOURCE_KEY = "script";

public ConfScriptTask() {
}

@NotNull
@Override
public JsonCodec<JsonValue> inputCodec() {
    return JsonCodecs.RAW;
}

@NotNull
@Override
public JsonCodec<JsonValue> outputCodec() {
    return JsonCodecs.RAW;
}
