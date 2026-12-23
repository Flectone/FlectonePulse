package net.flectone.pulse.module.command.flectonepulse.editor.model;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

public record EditorPatchResult(
        boolean success,
        List<PatchOperation> operations,
        Map<String, String> images,
        @Nullable String authMode,
        @Nullable Integer trialRemaining,
        @Nullable Integer trialLimit,
        @Nullable String errorCode,
        @Nullable String errorMessage
) {

    public static EditorPatchResult ok(List<PatchOperation> operations, Map<String, String> images, String authMode, @Nullable Integer trialRemaining, @Nullable Integer trialLimit) {
        return new EditorPatchResult(true, operations, images, authMode, trialRemaining, trialLimit, null, null);
    }

    public static EditorPatchResult error(String errorCode, String errorMessage) {
        return new EditorPatchResult(false, List.of(), Map.of(), null, null, null, errorCode, errorMessage);
    }

}
