package net.flectone.pulse.module.command.flectonepulse.editor.model;

import tools.jackson.databind.node.ObjectNode;

public record SessionMedia(
        ObjectNode images,
        ObjectNode textures
) {
}
