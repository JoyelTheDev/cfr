package org.benf.cfr.test;

import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.api.OutputSinkFactory;
import org.benf.cfr.reader.api.OutputSinkFactory.Sink;
import org.benf.cfr.reader.api.SinkReturns.DecompiledMultiVer;
import org.benf.cfr.reader.util.getopt.OptionsImpl;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModernJavaRoundTripTest {

    @TempDir
    Path tempDir;

    @Test
    void recordAndInstanceofPatternRoundTrip() throws IOException {
        String source = """
            public class RecordSample {
                public record Point(int x, int y) {}

                public static int sum(Object o) {
                    if (o instanceof Point p) {
                        return p.x() + p.y();
                    }
                    return -1;
                }
            }
            """;

        String decompiled = roundTrip("RecordSample", source);
        assertTrue(decompiled.contains("instanceof Point"), "Expected instanceof pattern:\n" + decompiled);
    }

    @Test
    void switchExpressionAndTextBlockRoundTrip() throws IOException {
        String source = """
            public class SwitchExprSample {
                public static String describe(int code) {
                    String label = switch (code) {
                        case 1, 2 -> "low";
                        case 3 -> "mid";
                        default -> "high";
                    };
                    return \"\"\"
                        level: %s
                        \"\"\".formatted(label);
                }
            }
            """;

        String decompiled = roundTrip("SwitchExprSample", source);
        assertFalse(decompiled.isBlank());
    }

    @Test
    @Disabled("Enable once SwitchBootstraps.typeSwitch resugaring is implemented")
    void java21PatternMatchingSwitchRoundTrip() throws IOException {
        String source = """
            public class PatternSwitchSample {
                public static String format(Object obj) {
                    return switch (obj) {
                        case Integer i when i > 0 -> "pos:" + i;
                        case Integer i -> "int:" + i;
                        case String s -> "str:" + s;
                        case null -> "null";
                        default -> "other";
                    };
                }
            }
            """;

        String decompiled = roundTrip("PatternSwitchSample", source);
        assertFalse(decompiled.contains("SwitchBootstraps"), "Raw SwitchBootstraps leaked:\n" + decompiled);
        assertTrue(decompiled.contains("when"), "Expected guarded pattern case:\n" + decompiled);
    }

    @Test
    @Disabled("Enable once Java 21 record deconstruction pattern resugaring is implemented")
    void java21RecordPatternRoundTrip() throws IOException {
        String source = """
            public class RecordPatternSample {
                public record Pair(String key, int value) {}

                public static int extract(Object obj) {
                    if (obj instanceof Pair(String k, int v) && !k.isEmpty()) {
                        return v;
                    }
                    return 0;
                }
            }
            """;

        String decompiled = roundTrip("RecordPatternSample", source);
        assertFalse(decompiled.contains("MatchException"), "Synthetic MatchException leaked:\n" + decompiled);
    }

    private String roundTrip(String className, String originalSource) throws IOException {
        Path srcDir = Files.createDirectories(tempDir.resolve("src"));
        Path classesDir = Files.createDirectories(tempDir.resolve("classes"));
        Path decompiledSrcDir = Files.createDirectories(tempDir.resolve("decompiled-src"));
        Path recompiledClassesDir = Files.createDirectories(tempDir.resolve("recompiled-classes"));

        Path originalFile = srcDir.resolve(className + ".java");
        Files.writeString(originalFile, originalSource, StandardCharsets.UTF_8);

        compileOrFail(originalFile, classesDir, "Original fixture failed to compile");

        Path classFile = classesDir.resolve(className + ".class");
        String decompiled = decompile(classFile);

        Path decompiledFile = decompiledSrcDir.resolve(className + ".java");
        Files.writeString(decompiledFile, decompiled, StandardCharsets.UTF_8);

        compileOrFail(decompiledFile, recompiledClassesDir,
            "Decompiled output failed to recompile:\n----- DECOMPILED -----\n" + decompiled + "\n----------------------");

        return decompiled;
    }

    private String decompile(Path classFile) {
        Map<String, String> options = new HashMap<>();
        options.put(OptionsImpl.SHOW_CFR_VERSION.getName(), "false");
        options.put(OptionsImpl.DUMP_EXCEPTION_STACK_TRACE.getName(), "false");

        List<DecompiledMultiVer> results = new ArrayList<>();
        Sink<DecompiledMultiVer> javaSink = results::add;

        OutputSinkFactory sinkFactory = new OutputSinkFactory() {
            @Override
            public List<SinkClass> getSupportedSinks(SinkType sinkType, Collection<SinkClass> available) {
                if (sinkType == SinkType.JAVA) {
                    return Collections.singletonList(SinkClass.DECOMPILED_MULTIVER);
                }
                return Collections.singletonList(SinkClass.STRING);
            }

            @SuppressWarnings("unchecked")
            @Override
            public <T> Sink<T> getSink(SinkType sinkType, SinkClass sinkClass) {
                if (sinkType == SinkType.JAVA && sinkClass == SinkClass.DECOMPILED_MULTIVER) {
                    return (Sink<T>) javaSink;
                }
                return ignored -> {};
            }
        };

        CfrDriver driver = new CfrDriver.Builder()
            .withOptions(options)
            .withOutputSink(sinkFactory)
            .build();
        driver.analyse(Collections.singletonList(classFile.toAbsolutePath().toString()));

        assertEquals(1, results.size(), "Expected exactly 1 decompiled unit for " + classFile);
        return results.get(0).getJava();
    }

    private void compileOrFail(Path javaFile, Path outputDir, String failureHeader) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "System JavaCompiler is unavailable (ensure tests run on a full JDK)");

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjects(javaFile.toFile());
            List<String> compilerOptions = List.of("-d", outputDir.toAbsolutePath().toString());

            Boolean success = compiler.getTask(null, fileManager, diagnostics, compilerOptions, null, units).call();
            if (!Boolean.TRUE.equals(success)) {
                String errors = diagnostics.getDiagnostics().stream()
                    .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                    .map(d -> "Line " + d.getLineNumber() + ": " + d.getMessage(null))
                    .collect(Collectors.joining("\n"));
                assertTrue(false, failureHeader + "\n" + errors);
            }
        }
    }
}
