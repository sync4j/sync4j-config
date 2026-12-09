package com.fathzer.sync4j.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fathzer.plugin.loader.PluginLoader;
import com.fathzer.plugin.loader.classloader.ClassLoaderPluginLoader;
import com.fathzer.plugin.loader.jar.FolderPluginLoader;
import com.fathzer.plugin.loader.jar.JarPluginLoader;
import com.fathzer.plugin.loader.utils.FileUtils;

/**
 * Finds the implementations of an extension point (for instance, the {@link com.fathzer.sync4j.FileProviderFactory} of the providers).
 * <p>
 * They are searched:
 * </p>
 * <ul>
 * <li>on the classpath of the application</li>
 * <li>in a directory (optional). It allows to add a plugin or a provider to an application without rebuilding it. Each jar file of the directory, and each
 * sub folder of the directory (its jar files, the ones of its own sub folders are not searched; if one of them can't be read, the folder is logged and ignored) is a plugin, loaded by a class loader of its own.
 * <br>A plugin can use the classes of the application, and its own classes. The jars of a sub folder see each other, so it can contain the dependencies of the plugin
 * (the dependencies that the application has already are not needed). The plugins do not see each other, they can use different versions of a library.</li>
 * </ul>
 * <p>
 * An implementation is declared, as for {@link java.util.ServiceLoader}, in the <code>META-INF/services/&lt;full name of the interface&gt;</code> file of its jar,
 * and must have a public constructor without argument.
 * <br>An implementation that can't be loaded is logged and ignored: it does not prevent the other ones to be discovered.
 * </p>
 */
public final class PluginDiscovery {
    private static final Logger log = LoggerFactory.getLogger(PluginDiscovery.class);

    private PluginDiscovery() {
        // Utility class
    }

    /**
     * Discovers the implementations of an interface.
     * @param type the interface (the implementations need a public constructor without argument)
     * @param jarDirectory a directory that contains jar files and sub folders of jar files (null, or a directory that does not exist, to search the classpath only)
     * @param <T> the type of the implementations
     * @return the implementations, the ones of the classpath first. The jars and the sub folders of the directory are read in alphabetical order.
     */
    public static <T> List<T> discover(Class<T> type, Path jarDirectory) {
        final List<T> result = new ArrayList<>();
        final ClassLoader appLoader = PluginDiscovery.class.getClassLoader();
        try {
            result.addAll(new ClassLoaderPluginLoader()
                    .withExceptionConsumer(e -> log.warn("A {} of the classpath can't be loaded", type.getSimpleName(), e))
                    .getPlugins(appLoader, type));
        } catch (IOException e) {
            log.warn("The classpath can't be searched for {}", type.getSimpleName(), e);
        }
        if (jarDirectory != null && Files.isDirectory(jarDirectory)) {
            try (Stream<Path> entries = Files.list(jarDirectory)) {
                for (Path entry : entries.sorted(Comparator.naturalOrder()).toList()) {
                    if (Files.isDirectory(entry)) {
                        result.addAll(discover(type, entry, new FolderPluginLoader(appLoader)));
                    } else if (FileUtils.IS_JAR.test(entry, attributes(entry))) {
                        result.addAll(discover(type, entry, new JarPluginLoader(appLoader)));
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.warn("The directory {} can't be read", jarDirectory, e);
            }
        } else if (jarDirectory != null) {
            log.debug("The plugin directory {} does not exist", jarDirectory);
        }
        return result;
    }

    private static BasicFileAttributes attributes(Path file) throws IOException {
        return Files.readAttributes(file, BasicFileAttributes.class);
    }

    /**
     * Discovers the implementations of a plugin (a jar, or a folder of jars).
     * @param type the interface
     * @param plugin the jar or the folder
     * @param loader the loader of the plugin, its parent is the class loader of the application: the plugin can use its classes
     */
    private static <T> List<T> discover(Class<T> type, Path plugin, PluginLoader<Path> loader) {
        try {
            return loader.withExceptionConsumer(e -> log.warn("A {} of {} can't be loaded", type.getSimpleName(), plugin, e)).getPlugins(plugin, type);
        } catch (IOException | RuntimeException e) {
            log.warn("{} can't be searched for {}", plugin, type.getSimpleName(), e);
            return List.of();
        }
    }
}
