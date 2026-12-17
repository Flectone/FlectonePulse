package net.flectone.pulse.platform.registry;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

/**
 * Per-addon class loader that isolates JAR resources (so addons never collide on paths like
 * {@code localizations/en_us.yml}) while allowing cross-addon class lookups for dependencies.
 */
final class AddonClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final List<AddonClassLoader> peers;

    AddonClassLoader(@NonNull URL jarUrl, @NonNull ClassLoader parent, @NonNull List<AddonClassLoader> peers) {
        super(new URL[]{jarUrl}, parent);
        this.peers = peers;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        try {
            return super.loadClass(name, resolve);
        } catch (ClassNotFoundException primary) {
            for (AddonClassLoader peer : peers) {
                if (peer == this) continue;

                try {
                    return peer.loadLocalClass(name, resolve);
                } catch (ClassNotFoundException _) {
                }
            }

            throw primary;
        }
    }

    private Class<?> loadLocalClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                loaded = findClass(name);
            }

            if (resolve) {
                resolveClass(loaded);
            }

            return loaded;
        }
    }

    @Override
    public @Nullable URL getResource(String name) {
        URL local = findResource(name);
        return local != null ? local : super.getResource(name);
    }

}
