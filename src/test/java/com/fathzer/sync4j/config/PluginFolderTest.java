package com.fathzer.sync4j.config;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fathzer.sync4j.FileProviderFactory;

/** Tests the plugins that are a folder of jars: the jars of a folder see each other, the ones of different folders do not. */
class PluginFolderTest {
    private static final String HELPER = """
            package jarplugin;
            public class Helper {
              public static String name() { return "%s"; }
            }
            """;
    /** A factory whose type needs a class of another jar. */
    private static final String FACTORY = """
            package jarplugin;
            public class %s implements com.fathzer.sync4j.FileProviderFactory<Void> {
              public String type() { return "%s-" + Helper.name(); }
              public Class<Void> configType() { return Void.class; }
              public com.fathzer.sync4j.util.IOLambda.IOFunction<String, com.fathzer.sync4j.FileProvider> create(Void config) {
                return root -> new com.fathzer.sync4j.memory.MemoryFileProvider();
              }
            }
            """;

    @TempDir
    Path tmp;

    /** Builds a folder with the jar of a helper class and the jar of a factory that needs it (the helper says what it is). */
    private Path plugin(String folder, String factory, String helperName) throws IOException {
        final Path directory = Files.createDirectories(tmp.resolve("plugins").resolve(folder));
        final Path helper = directory.resolve("helper.jar");
        TestJars.build(helper, Map.of("jarplugin.Helper", HELPER.formatted(helperName)), Map.of());
        TestJars.build(directory.resolve("factory.jar"), Map.of("jarplugin." + factory, FACTORY.formatted(factory, folder)),
                Map.of(FileProviderFactory.class.getName(), List.of("jarplugin." + factory)), List.of(helper));
        return directory;
    }

    @SuppressWarnings("rawtypes")
    private List<String> types() {
        return ((List<FileProviderFactory>) PluginDiscovery.discover(FileProviderFactory.class, tmp.resolve("plugins"))).stream().map(FileProviderFactory::type)
                .filter(t -> !Set.of("local", "memory", "test-memory").contains(t)).toList();
    }

    @Test
    void testTheJarsOfAFolderSeeEachOther() throws IOException {
        plugin("library", "LibraryFactory", "one");

        // The factory is in a jar, and the class it needs is in another one
        assertEquals(List.of("library-one"), types());
        assertEquals("library-one", ProviderRegistry.withDefaults(tmp.resolve("plugins")).get("library-one").type());
    }

    @Test
    void testTheFoldersAreIsolated() throws IOException {
        // The two folders have a class with the same name, that does not do the same thing
        plugin("a", "FactoryA", "one");
        plugin("b", "FactoryB", "two");

        assertEquals(List.of("a-one", "b-two"), types());
    }

    @Test
    void testTheEntriesOfTheDirectoryAreReadInAlphabeticalOrder() throws IOException {
        final Path directory = Files.createDirectories(tmp.resolve("plugins"));
        TestJars.build(directory.resolve("1-first.jar"), Map.of("jarplugin.First", FACTORY.formatted("First", "first").replace("Helper.name()", "\"jar\"")),
                Map.of(FileProviderFactory.class.getName(), List.of("jarplugin.First")));
        plugin("2-folder", "Second", "folder");
        TestJars.build(directory.resolve("3-last.jar"), Map.of("jarplugin.Last", FACTORY.formatted("Last", "last").replace("Helper.name()", "\"jar\"")),
                Map.of(FileProviderFactory.class.getName(), List.of("jarplugin.Last")));

        assertEquals(List.of("first-jar", "2-folder-folder", "last-jar"), types());
    }

    @Test
    void testAFolderThatCanNotBeReadIsIgnored() throws IOException {
        final Path directory = Files.createDirectories(tmp.resolve("plugins"));
        // Nothing to load
        Files.createDirectories(directory.resolve("0-empty"));
        Files.writeString(Files.createDirectories(directory.resolve("1-no-jar")).resolve("readme.txt"), "Not a jar");
        // The jars of the sub folders of a plugin folder are not searched
        final Path nested = plugin("2-nested", "NestedFactory", "nested");
        Files.createDirectories(nested.resolve("deeper"));
        Files.move(nested.resolve("factory.jar"), nested.resolve("deeper").resolve("factory.jar"));
        // A broken jar makes its folder incomplete: it is ignored, but not the other plugins
        final Path partly = plugin("3-partly", "PartlyFactory", "ok");
        Files.writeString(partly.resolve("0-broken.jar"), "Not a jar");
        plugin("4-valid", "ValidFactory", "ok");

        assertEquals(List.of("4-valid-ok"), types());
    }
}
