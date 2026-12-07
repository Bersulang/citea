package com.zyh.kbqa.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 启动前检查 application.yml 引用的环境变量是否都已在 .env（或系统环境变量）中配置，
 * 缺少时一次性列出全部变量名，避免 Spring 报出难以理解的类型转换错误。
 */
public final class EnvCheck {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)}");

    private EnvCheck() {
    }

    public static void verifyOrExit() {
        Set<String> required = new TreeSet<>();
        try (InputStream in = EnvCheck.class.getResourceAsStream("/application.yml")) {
            if (in == null) {
                return;
            }
            Matcher m = PLACEHOLDER.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            while (m.find()) {
                required.add(m.group(1));
            }
        } catch (IOException e) {
            return;
        }
        // 与 application.yml 中 spring.config.import 的查找位置一致
        Properties dotenv = new Properties();
        for (String candidate : List.of(".env", "../.env")) {
            Path p = Path.of(candidate);
            if (Files.isRegularFile(p)) {
                try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    dotenv.load(r);
                } catch (IOException ignored) {
                    // 读取失败按未配置处理
                }
            }
        }
        List<String> missing = required.stream()
                .filter(k -> isBlank(System.getenv(k)) && isBlank(System.getProperty(k)) && isBlank(dotenv.getProperty(k)))
                .toList();
        if (!missing.isEmpty()) {
            System.err.println("项目根目录 .env 缺少以下配置：" + String.join("、", missing) + "。请参照 .env.example 补全后重新启动。");
            System.exit(1);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
