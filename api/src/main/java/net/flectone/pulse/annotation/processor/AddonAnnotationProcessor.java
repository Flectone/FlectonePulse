package net.flectone.pulse.annotation.processor;

import net.flectone.pulse.AddonInitializer;
import net.flectone.pulse.annotation.Addon;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.*;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.FileObject;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.Writer;
import java.util.Set;

/**
 * Generates {@code flectonepulse.yml} from classes annotated with {@link Addon}.
 *
 * @author TheFaser
 * @since 1.16.0
 */
@SupportedAnnotationTypes("net.flectone.pulse.annotation.Addon")
public class AddonAnnotationProcessor extends AbstractProcessor {

    private boolean generated;

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        if (roundEnv.processingOver()) return false;

        TypeElement initializerElement = processingEnv.getElementUtils().getTypeElement(AddonInitializer.class.getName());
        TypeMirror initializerType = initializerElement == null ? null : initializerElement.asType();

        for (Element element : roundEnv.getElementsAnnotatedWith(Addon.class)) {
            if (element.getKind() != ElementKind.CLASS || !(element instanceof TypeElement typeElement)) {
                error(element, "@Addon can only be applied to a class");
                continue;
            }

            if (!typeElement.getModifiers().contains(Modifier.PUBLIC)) {
                error(element, "@Addon class must be public");
                continue;
            }

            if (typeElement.getModifiers().contains(Modifier.ABSTRACT)) {
                error(element, "@Addon class must not be abstract");
                continue;
            }

            if (initializerType != null && !processingEnv.getTypeUtils().isAssignable(typeElement.asType(), initializerType)) {
                error(element, "@Addon class must implement " + AddonInitializer.class.getName());
                continue;
            }

            Addon addon = typeElement.getAnnotation(Addon.class);
            String id = addon.id().trim();
            if (!AddonInitializer.ID_PATTERN.matcher(id).matches()) {
                error(element, "@Addon id '" + addon.id() + "' must match [a-z0-9][a-z0-9_-]*");
                continue;
            }

            if (!validateLibraries(element, addon.libraries())) {
                continue;
            }

            // external addons registered via AddonRegistry#register may take constructor arguments
            // and do not need a standalone flectonepulse.yml descriptor
            if (!hasPublicNoArgConstructor(typeElement)) {
                continue;
            }

            if (generated) {
                error(element, "Multiple @Addon classes found in the same jar");
                continue;
            }

            writeDescriptor(typeElement, addon, id);
            generated = true;
        }

        return true;
    }

    private boolean hasPublicNoArgConstructor(TypeElement typeElement) {
        for (Element enclosed : typeElement.getEnclosedElements()) {
            if (enclosed.getKind() != ElementKind.CONSTRUCTOR) continue;

            ExecutableElement constructor = (ExecutableElement) enclosed;
            if (constructor.getParameters().isEmpty() && constructor.getModifiers().contains(Modifier.PUBLIC)) {
                return true;
            }
        }

        return false;
    }

    private boolean validateLibraries(Element element, String[] libraries) {
        boolean valid = true;
        for (String coordinate : libraries) {
            String[] parts = coordinate.trim().split(":");
            if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
                error(element, "@Addon library '" + coordinate + "' must use 'groupId:artifactId:version' format");
                valid = false;
            }
        }

        return valid;
    }

    private void writeDescriptor(TypeElement typeElement, Addon addon, String id) {
        String name = addon.name().isEmpty() ? id : addon.name();
        String mainClass = processingEnv.getElementUtils().getBinaryName(typeElement).toString();

        StringBuilder yaml = new StringBuilder();
        yaml.append("id: ").append(quote(id)).append('\n');
        yaml.append("name: ").append(quote(name)).append('\n');
        yaml.append("version: ").append(quote(addon.version())).append('\n');
        yaml.append("main: ").append(quote(mainClass)).append('\n');
        appendList(yaml, "authors", addon.authors());
        appendList(yaml, "dependencies", addon.dependencies());
        appendList(yaml, "libraries", addon.libraries());

        try {
            FileObject file = processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", AddonInitializer.DESCRIPTOR_FILE, typeElement);
            try (Writer writer = file.openWriter()) {
                writer.write(yaml.toString());
            }
        } catch (IOException e) {
            error(typeElement, "Failed to write " + AddonInitializer.DESCRIPTOR_FILE + ": " + e.getMessage());
        }
    }

    private void appendList(StringBuilder yaml, String key, String[] values) {
        if (values.length == 0) {
            yaml.append(key).append(": []\n");
            return;
        }

        yaml.append(key).append(":\n");
        for (String value : values) {
            yaml.append("  - ").append(quote(value)).append('\n');
        }
    }

    private String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void error(Element element, String message) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }

}
