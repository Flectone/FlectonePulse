package net.flectone.pulse.module.command.flectonepulse.editor.model;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

public record PatchOperation(
        String file,
        String op,
        String path,
        @Nullable JsonNode value
) {
}
