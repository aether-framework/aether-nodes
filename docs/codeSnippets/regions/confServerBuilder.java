@NotNull
public static LanguageServer.Builder server() {
    return LanguageServer.builder(features()).serverInfo(SERVER_NAME, SERVER_VERSION);
}
