package com.zyh.kbqa.document;

import com.zyh.kbqa.common.ProjectPaths;
import com.zyh.kbqa.config.UploadProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** 原始文件存放在服务端受控目录 {UPLOAD_DIR}/{kbId}/ 下，文件名随机生成。 */
@Slf4j
@Component
public class FileStorage {

    private final Path root;

    public FileStorage(UploadProperties props) {
        this.root = ProjectPaths.resolve(props.dir());
    }

    public String save(Long kbId, String ext, byte[] content) {
        try {
            Path dir = root.resolve(String.valueOf(kbId));
            Files.createDirectories(dir);
            Path file = dir.resolve(UUID.randomUUID() + "." + ext);
            Files.write(file, content);
            return root.relativize(file).toString();
        } catch (IOException e) {
            throw new UncheckedIOException("保存文件失败", e);
        }
    }

    public byte[] read(String storagePath) {
        try {
            return Files.readAllBytes(root.resolve(storagePath));
        } catch (IOException e) {
            throw new UncheckedIOException("读取文件失败", e);
        }
    }

    public void deleteQuietly(String storagePath) {
        try {
            Files.deleteIfExists(root.resolve(storagePath));
        } catch (IOException e) {
            log.warn("删除文件失败：{}", storagePath, e);
        }
    }
}
