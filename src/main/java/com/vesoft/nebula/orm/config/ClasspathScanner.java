package com.vesoft.nebula.orm.config;

import java.io.File;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Scans classpath directories and JARs for classes carrying specified annotations. */
final class ClasspathScanner {
    private ClasspathScanner() {
    }

    @SafeVarargs
    static Set<Class<?>> scan(
            String basePackage, Class<? extends Annotation>... requiredAnnotations) {
        if (basePackage == null || basePackage.trim().isEmpty()) {
            throw new IllegalArgumentException("Base package must not be blank");
        }
        String normalized = basePackage.trim();
        String path = normalized.replace('.', '/');
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = ClasspathScanner.class.getClassLoader();
        }
        Set<Class<?>> matches = new LinkedHashSet<>();
        try {
            Enumeration<URL> resources = loader.getResources(path);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                String protocol = url.getProtocol();
                if ("file".equals(protocol)) {
                    String decoded =
                            URLDecoder.decode(url.getPath(), StandardCharsets.UTF_8.name());
                    scanDirectory(new File(decoded), normalized, loader, requiredAnnotations,
                            matches);
                } else if ("jar".equals(protocol)) {
                    JarURLConnection connection = (JarURLConnection) url.openConnection();
                    try (JarFile jarFile = connection.getJarFile()) {
                        scanJar(jarFile, path, loader, requiredAnnotations, matches);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to scan package: " + basePackage, e);
        }
        return matches;
    }

    private static void scanDirectory(
            File dir,
            String packageName,
            ClassLoader loader,
            Class<? extends Annotation>[] annotations,
            Set<Class<?>> matches) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(
                        file, packageName + "." + file.getName(), loader, annotations, matches);
            } else if (file.getName().endsWith(".class")
                    && !file.getName().equals("package-info.class")) {
                String simple = file.getName().substring(0, file.getName().length() - 6);
                String className = packageName + "." + simple;
                tryRegister(className, loader, annotations, matches);
            }
        }
    }

    private static void scanJar(
            JarFile jarFile,
            String packagePath,
            ClassLoader loader,
            Class<? extends Annotation>[] annotations,
            Set<Class<?>> matches) {
        String prefix = packagePath.endsWith("/") ? packagePath : packagePath + "/";
        Enumeration<JarEntry> entries = jarFile.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!entry.isDirectory()
                    && name.startsWith(prefix)
                    && name.endsWith(".class")
                    && !name.endsWith("/package-info.class")) {
                String className =
                        name.substring(0, name.length() - 6).replace('/', '.');
                tryRegister(className, loader, annotations, matches);
            }
        }
    }

    private static void tryRegister(
            String className,
            ClassLoader loader,
            Class<? extends Annotation>[] annotations,
            Set<Class<?>> matches) {
        try {
            Class<?> candidate = Class.forName(className, false, loader);
            for (Class<? extends Annotation> annotation : annotations) {
                if (candidate.isAnnotationPresent(annotation)) {
                    matches.add(candidate);
                    return;
                }
            }
        } catch (ClassNotFoundException | LinkageError ignored) {
            // Skip unloadable classes on the classpath.
        }
    }
}
