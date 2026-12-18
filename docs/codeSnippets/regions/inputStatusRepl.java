return switch (result.status()) {
    case COMPLETE -> "evaluate";
    case INCOMPLETE -> "read another line";
    case INVALID -> "show diagnostics";
    case EMPTY -> "show prompt";
};
