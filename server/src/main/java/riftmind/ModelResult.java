package riftmind;

/** Usage metadata shared by direct replies and typed agent results. */
interface ModelResult {
    int inputTokens();
    int outputTokens();
    String error();
}
