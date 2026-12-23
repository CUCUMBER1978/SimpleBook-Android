package org.gradle.wrapper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 最小化 Gradle Wrapper（入口类名与官方一致：org.gradle.wrapper.GradleWrapperMain）。
 *
 * 功能：读取 gradle/wrapper/gradle-wrapper.properties 中的 distributionUrl，
 * 若本机尚未解压该 Gradle 发行版，则下载并解压到 GRADLE_USER_HOME/wrapper/dists 下，
 * 最后以 org.gradle.launcher.GradleMain 启动 Gradle 并把退出码原样返回。
 *
 * 用法与官方 wrapper 完全一致：gradlew.bat <任务参数...>
 */
public class GradleWrapperMain {

    private static final Pattern VERSION_PATTERN = Pattern.compile("gradle-([0-9]+(?:\\.[0-9]+)*)-.*\\.zip");

    public static void main(String[] args) throws Exception {
        File jarFile = new File(GradleWrapperMain.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        File wrapperDir = jarFile.getParentFile();          // <project>/gradle/wrapper
        File projectDir = wrapperDir.getParentFile().getParentFile();

        File propFile = new File(wrapperDir, "gradle-wrapper.properties");
        if (!propFile.isFile()) {
            System.err.println("ERROR: gradle-wrapper.properties not found: " + propFile);
            System.exit(1);
        }

        Properties props = new Properties();
        try (InputStream in = new FileInputStream(propFile)) {
            props.load(in);
        }
        String distUrl = props.getProperty("distributionUrl");
        if (distUrl == null || distUrl.trim().isEmpty()) {
            System.err.println("ERROR: distributionUrl missing in gradle-wrapper.properties");
            System.exit(1);
        }
        distUrl = distUrl.trim();

        String gradleUserHome = System.getenv("GRADLE_USER_HOME");
        if (gradleUserHome == null || gradleUserHome.trim().isEmpty()) {
            gradleUserHome = System.getProperty("user.home") + File.separator + ".gradle";
        }

        String zipName = distUrl.substring(distUrl.lastIndexOf('/') + 1);
        File distsRoot = new File(gradleUserHome, "wrapper" + File.separator + "dists");
        String version = versionFromZipName(zipName);
        File gradleHome = new File(distsRoot, zipName.replaceAll("\\.zip$", ""));
        File launcherJar = new File(gradleHome, "lib" + File.separator + "gradle-launcher-" + version + ".jar");

        if (!launcherJar.isFile()) {
            // 兼容 Android Studio 已下载过的发行版（其目录带哈希子目录）
            File reused = findExistingDist(distsRoot, "gradle-launcher-" + version + ".jar");
            if (reused != null) {
                gradleHome = reused.getParentFile().getParentFile();
                launcherJar = reused;
                System.out.println("Reusing Gradle distribution: " + gradleHome);
            } else {
                System.out.println("Downloading Gradle distribution: " + distUrl);
                if (!distsRoot.isDirectory() && !distsRoot.mkdirs()) {
                    System.err.println("ERROR: cannot create " + distsRoot);
                    System.exit(1);
                }
                File zipFile = new File(distsRoot, zipName);
                download(distUrl, zipFile);
                System.out.println("Unzipping to: " + gradleHome);
                unzip(zipFile, distsRoot);
                if (!zipFile.delete()) {
                    zipFile.deleteOnExit();
                }
                if (!launcherJar.isFile()) {
                    File found = findExistingDist(distsRoot, "gradle-launcher-" + version + ".jar");
                    if (found != null) {
                        gradleHome = found.getParentFile().getParentFile();
                        launcherJar = found;
                    } else {
                        System.err.println("ERROR: distribution unpacked but launcher jar not found under " + distsRoot);
                        System.exit(1);
                    }
                }
            }
        }

        String javaExe = System.getProperty("java.home") + File.separator + "bin"
                + File.separator + "java" + (isWindows() ? ".exe" : "");
        String classpath = new File(gradleHome, "lib" + File.separator + "*").getAbsolutePath();

        List<String> cmd = new ArrayList<String>();
        cmd.add(javaExe);
        cmd.add("-Dorg.gradle.appname=gradlew");
        cmd.add("-classpath");
        cmd.add(classpath);
        cmd.add("org.gradle.launcher.GradleMain");
        for (String a : args) {
            cmd.add(a);
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(projectDir);
        pb.inheritIO();
        Process p = pb.start();
        System.exit(p.waitFor());
    }

    private static String versionFromZipName(String zipName) {
        Matcher m = VERSION_PATTERN.matcher(zipName);
        if (m.find()) {
            return m.group(1);
        }
        throw new IllegalStateException("Cannot parse Gradle version from: " + zipName);
    }

    private static File findExistingDist(File distsRoot, String launcherName) {
        if (!distsRoot.isDirectory()) {
            return null;
        }
        File[] children = distsRoot.listFiles();
        if (children == null) {
            return null;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                File candidate = findLauncherIn(child, launcherName, 0);
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static File findLauncherIn(File dir, String launcherName, int depth) {
        if (depth > 4) {
            return null;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return null;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                File hit = findLauncherIn(child, launcherName, depth + 1);
                if (hit != null) {
                    return hit;
                }
            } else if (child.getName().equals(launcherName)) {
                return child;
            }
        }
        return null;
    }

    private static void download(String url, File dest) throws IOException {
        File tmp = new File(dest.getAbsolutePath() + ".part");
        HttpURLConnection conn = null;
        String current = url;
        for (int i = 0; i < 8; i++) {
            URL u = new URL(current);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "gradle-wrapper-minimal/1.0");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) {
                    throw new IOException("Redirect without Location from " + current);
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect();
                throw new IOException("HTTP " + code + " from " + current);
            }
            break;
        }
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                total += n;
                if (total % (10 * 1024 * 1024) < 65536) {
                    System.out.print(".");
                    System.out.flush();
                }
            }
            System.out.println();
        } finally {
            conn.disconnect();
        }
        if (!tmp.renameTo(dest)) {
            throw new IOException("Cannot rename " + tmp + " to " + dest);
        }
    }

    private static void unzip(File zipFile, File destDir) throws IOException {
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = zin.getNextEntry()) != null) {
                File out = new File(destDir, entry.getName());
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) {
                        throw new IOException("Cannot create dir " + out);
                    }
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                        throw new IOException("Cannot create dir " + parent);
                    }
                    try (FileOutputStream fout = new FileOutputStream(out)) {
                        int n;
                        while ((n = zin.read(buf)) > 0) {
                            fout.write(buf, 0, n);
                        }
                    }
                }
                zin.closeEntry();
            }
        }
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase().contains("win");
    }
}
