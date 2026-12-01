package com.irisoptic.jarhost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Shared test helper for dynamically compiling test Spider JARs and synthetic ZIP fixtures.
 */
final class TestJarBuilder {
    static final String SAMPLE_SPIDER_CLASS = "com.github.catvod.spider.SampleDesktopSpider";

    private TestJarBuilder() {
    }

    static Path buildSampleSpiderJar(Path workDir) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("System JavaCompiler is unavailable (JDK required)");
        }

        Path srcDir = workDir.resolve("src");
        Path outDir = workDir.resolve("classes");
        Files.createDirectories(srcDir.resolve("com/github/catvod/spider"));
        Files.createDirectories(outDir);

        Path javaFile = srcDir.resolve("com/github/catvod/spider/SampleDesktopSpider.java");
        Files.writeString(javaFile, sampleSpiderSource(), StandardCharsets.UTF_8);

        String classpath = System.getProperty("java.class.path");
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            Iterable<? extends javax.tools.JavaFileObject> units = fm.getJavaFileObjects(javaFile.toFile());
            List<String> options = List.of("-cp", classpath, "-d", outDir.toString());
            Boolean ok = compiler.getTask(null, fm, null, options, null, units).call();
            if (!Boolean.TRUE.equals(ok)) {
                throw new IllegalStateException("Failed to compile SampleDesktopSpider.java");
            }
        }

        Path jarPath = workDir.resolve("sample-spider.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath));
             Stream<Path> walk = Files.walk(outDir)) {
            List<Path> classFiles = walk.filter(Files::isRegularFile).toList();
            for (Path file : classFiles) {
                String entryName = outDir.relativize(file).toString().replace('\\', '/');
                jos.putNextEntry(new JarEntry(entryName));
                jos.write(Files.readAllBytes(file));
                jos.closeEntry();
            }
        }
        return jarPath;
    }

    static Path buildSyntheticJar(Path jarPath, List<String> entries) throws IOException {
        Files.createDirectories(jarPath.getParent());
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (String entry : entries) {
                jos.putNextEntry(new JarEntry(entry));
                jos.write(("stub:" + entry).getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }
        return jarPath;
    }

    private static String sampleSpiderSource() {
        return """
                package com.github.catvod.spider;

                import android.content.Context;
                import android.content.SharedPreferences;
                import android.net.Uri;
                import android.text.TextUtils;
                import android.util.Base64;
                import android.util.Log;
                import com.github.catvod.crawler.Spider;
                import java.nio.charset.StandardCharsets;
                import java.util.HashMap;
                import java.util.List;
                import org.json.JSONArray;
                import org.json.JSONObject;

                public class SampleDesktopSpider extends Spider {
                    private String pkgName = "";
                    private String extConfig = "";

                    @Override
                    public void init(Context context, String extend) {
                        this.pkgName = context.getPackageName();
                        this.extConfig = extend == null ? "" : extend;
                        SharedPreferences prefs = context.getSharedPreferences("sample_spider", Context.MODE_PRIVATE);
                        prefs.edit().putString("last_ext", this.extConfig).apply();
                        Log.i("SampleSpider", "Initialized for " + pkgName);
                    }

                    @Override
                    public String homeContent(boolean filter) {
                        String encodedPkg = Base64.encodeToString(
                                pkgName.getBytes(StandardCharsets.UTF_8),
                                Base64.NO_WRAP
                        );
                        JSONObject root = new JSONObject();
                        JSONArray classes = new JSONArray();
                        classes.put(new JSONObject().put("type_id", "1").put("type_name", "Movies"));
                        root.put("class", classes);
                        root.put("pkg_b64", encodedPkg);
                        root.put("filter", filter);
                        root.put("ext", extConfig);
                        return root.toString();
                    }

                    @Override
                    public String categoryContent(
                            String tid,
                            String pg,
                            boolean filter,
                            HashMap<String, String> extend
                    ) {
                        JSONObject root = new JSONObject();
                        root.put("page", Integer.parseInt(TextUtils.isEmpty(pg) ? "1" : pg));
                        root.put("tid", tid);
                        root.put("area", extend == null ? "" : extend.getOrDefault("area", ""));
                        JSONArray list = new JSONArray();
                        list.put(new JSONObject().put("vod_id", "vid-101").put("vod_name", "Demo Movie"));
                        root.put("list", list);
                        return root.toString();
                    }

                    @Override
                    public String searchContent(String key, boolean quick) {
                        String decoded = new String(
                                Base64.decode(
                                        Base64.encodeToString(key.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP),
                                        Base64.NO_WRAP
                                ),
                                StandardCharsets.UTF_8
                        );
                        JSONObject root = new JSONObject();
                        root.put("query", decoded);
                        root.put("quick", quick);
                        JSONArray list = new JSONArray();
                        list.put(new JSONObject().put("vod_id", "search-1").put("vod_name", "Match: " + decoded));
                        root.put("list", list);
                        return root.toString();
                    }

                    @Override
                    public String detailContent(List<String> ids) {
                        String joined = TextUtils.join(",", ids);
                        JSONObject root = new JSONObject();
                        JSONArray list = new JSONArray();
                        list.put(new JSONObject().put("vod_id", joined).put("vod_name", "Detail " + joined));
                        root.put("list", list);
                        return root.toString();
                    }

                    @Override
                    public String playerContent(String flag, String id, List<String> vipFlags) {
                        Uri uri = Uri.parse("https://cdn.example.invalid/stream")
                                .buildUpon()
                                .appendQueryParameter("flag", flag)
                                .appendQueryParameter("id", id)
                                .build();
                        JSONObject root = new JSONObject();
                        root.put("parse", 0);
                        root.put("url", uri.toString());
                        root.put("vip_count", vipFlags == null ? 0 : vipFlags.size());
                        return root.toString();
                    }
                }
                """;
    }
}
