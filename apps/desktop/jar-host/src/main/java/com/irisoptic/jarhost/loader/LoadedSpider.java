package com.irisoptic.jarhost.loader;

import android.util.Log;
import com.github.catvod.crawler.Spider;
import java.io.Closeable;
import java.net.URLClassLoader;

/**
 * Holds a loaded {@link Spider} instance together with its shared {@link URLClassLoader}.
 *
 * <p>Closing a {@link LoadedSpider} only destroys the spider instance; the shared
 * {@link URLClassLoader} is owned and closed by {@link JarSpiderHost}.
 */
public final class LoadedSpider implements Closeable {
    private static final String TAG = "LoadedSpider";

    private final Spider spider;
    private final URLClassLoader classLoader;
    private final String className;

    public LoadedSpider(Spider spider, URLClassLoader classLoader) {
        this(spider, classLoader, spider == null ? "" : spider.getClass().getName());
    }

    public LoadedSpider(Spider spider, URLClassLoader classLoader, String className) {
        this.spider = spider;
        this.classLoader = classLoader;
        this.className = className == null ? "" : className;
    }

    public Spider spider() {
        return spider;
    }

    public URLClassLoader classLoader() {
        return classLoader;
    }

    public String className() {
        return className;
    }

    @Override
    public void close() {
        try {
            spider.destroy();
        } catch (Exception ex) {
            Log.w(TAG, "Spider.destroy() threw an exception", ex);
        }
    }
}
