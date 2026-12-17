package net.flectone.pulse.module.message.format.listener;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.annotation.Pulse;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.listener.PulseListener;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.model.event.message.MessageFormattingEvent;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import org.apache.commons.lang3.StringUtils;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class PulseLegacyColorListener implements PulseListener {

    private final FileFacade fileFacade;
    private final PermissionChecker permissionChecker;
    private final MessagePipeline messagePipeline;

    @Pulse(priority = Event.Priority.HIGHEST)
    public Event onMessageFormattingEvent(MessageFormattingEvent event) {
        MessageContext messageContext = event.context();
        if (!messageContext.isFlag(MessageFlag.LEGACY_COLOR_CONVERSION)) return event;
        if (messageContext.isFlag(MessageFlag.PLAYER_MESSAGE) && !permissionChecker.check(messageContext.sender(), fileFacade.permission().message().format().legacyColors())) return event;

        String message = messageContext.message();
        if (StringUtils.isEmpty(message)) return event;

        String converted = messagePipeline.convertLegacy(message);
        if (converted.equals(message)) return event;

        return event.withContext(messageContext.withMessage(converted));
    }

}
