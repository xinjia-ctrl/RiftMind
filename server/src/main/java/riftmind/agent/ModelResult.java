package riftmind.agent;

/** Usage metadata shared by direct replies and typed agent results. */
public interface ModelResult {
    int inputTokens();
    int outputTokens();
    String error();
}
