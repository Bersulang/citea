package com.zyh.kbqa.common;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 定位项目根目录（含 docker-compose.yml 的目录），让相对路径不受启动目录影响。
 */
public final class ProjectPaths {

    private ProjectPaths() {
    }

    public static Path root() {
        Path cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        if (Files.exists(cwd.resolve("docker-compose.yml"))) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.exists(parent.resolve("docker-compose.yml"))) {
            return parent;
        }
        return cwd;
    }

    public static Path resolve(String path) {
        Path p = Path.of(path);
        return p.isAbsolute() ? p : root().resolve(p).normalize();
    }
}
