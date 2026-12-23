package net.flectone.pulse.module.command.flectonepulse.editor.model;

import org.jspecify.annotations.Nullable;

public record EditorSessionResult(
        boolean success,
        @Nullable String sessionId,
        @Nullable String url,
        @Nullable String authMode,
        @Nullable Integer trialRemaining,
        @Nullable Integer trialLimit,
        @Nullable String errorCode,
        @Nullable String errorMessage
) {

    public static EditorSessionResult ok(String sessionId, String url, String authMode, @Nullable Integer trialRemaining, @Nullable Integer trialLimit) {
        return new EditorSessionResult(true, sessionId, url, authMode, trialRemaining, trialLimit, null, null);
    }

    public static EditorSessionResult error(String errorCode, String errorMessage) {
        return new EditorSessionResult(false, null, null, null, null, null, errorCode, errorMessage);
    }

}
