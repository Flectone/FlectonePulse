package net.flectone.pulse.annotation;

import java.lang.annotation.*;

/**
 * Marks an {@link net.flectone.pulse.AddonInitializer} entry point.
 *
 * @author TheFaser
 * @since 1.16.0
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Addon {

    /**
     * Unique lowercase addon identifier.
     *
     * @return the addon id
     */
    String id();

    /**
     * Display name shown in logs. Defaults to {@link #id()}.
     *
     * @return the display name
     */
    String name() default "";

    /**
     * Version string shown in logs.
     *
     * @return the version
     */
    String version() default "1.0.0";

    /**
     * Addon authors.
     *
     * @return the authors
     */
    String[] authors() default {};

    /**
     * Ids of other addons that must load and enable before this one.
     *
     * @return required addon ids
     */
    String[] dependencies() default {};

    /**
     * External Maven libraries ({@code groupId:artifactId:version}) downloaded before {@code onLoad} for standalone addons.
     *
     * @return required libraries
     */
    String[] libraries() default {};

}
