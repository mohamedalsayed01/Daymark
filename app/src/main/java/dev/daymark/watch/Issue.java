package dev.daymark.watch;

/** Stable, localizable failure categories. Never show exception text to the user. */
enum Issue {
    NONE,
    REPLY_STOPPED, INSTALL_STOPPED,
    MODEL_MISSING, NO_SPACE, VERIFY_FAILED, DOWNLOAD_FAILED, REMOVE_FAILED, STORAGE_FAILED,
    ENGINE_UNAVAILABLE, EMPTY_REPLY, INPUT_TOO_LONG, TIMEOUT, REPLY_FAILED
}
