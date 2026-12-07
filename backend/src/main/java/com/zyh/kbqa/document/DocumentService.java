package com.zyh.kbqa.document;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingOverride;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.config.UploadProperties;
import com.zyh.kbqa.document.parser.Block;
import com.zyh.kbqa.document.parser.DocumentParser;
import com.zyh.kbqa.document.parser.ParseException;
import com.zyh.kbqa.kb.KbService;
import com.zyh.kbqa.kb.KnowledgeBase;
import com.zyh.kbqa.model.EmbeddingModelService;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DocumentService {

    private final DocumentMapper documentMapper;
    private final DocChunkMapper chunkMapper;
    private final KbService kbService;
    private final FileStorage fileStorage;
    private final DocumentIngestService ingestService;
    private final EmbeddingModelService embeddingModelService;
    private final Map<String, DocumentParser> parsers;
    private final UploadProperties upload;

    public DocumentService(DocumentMapper documentMapper, DocChunkMapper chunkMapper, KbService kbService,
                           FileStorage fileStorage, DocumentIngestService ingestService,
                           EmbeddingModelService embeddingModelService,
                           List<DocumentParser> parsers, UploadProperties upload) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.kbService = kbService;
        this.fileStorage = fileStorage;
        this.ingestService = ingestService;
        this.embeddingModelService = embeddingModelService;
        this.parsers = parsers.stream().collect(Collectors.toMap(DocumentParser::fileType, Function.identity()));
        this.upload = upload;
    }

    public List<Document> list(Long userId, Long kbId) {
        kbService.requireOwned(kbId, userId);
        return documentMapper.selectList(new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, kbId)
                .orderByDesc(Document::getId));
    }

    public List<UploadResult> upload(Long userId, Long kbId, List<MultipartFile> files) {
        KnowledgeBase kb = kbService.requireOwned(kbId, userId);
        if (files == null || files.isEmpty()) {
            throw BizException.badRequest("请选择要上传的文件");
        }
        EmbeddingOverride embedding = embeddingModelService.resolveActive(userId);
        List<UploadResult> results = new ArrayList<>();
        for (MultipartFile file : files) {
            String name = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "未命名";
            try {
                results.add(uploadOne(kb, name, file, embedding));
            } catch (BizException e) {
                results.add(UploadResult.fail(name, e.getMessage()));
            }
        }
        kbService.touch(kbId);
        return results;
    }

    private UploadResult uploadOne(KnowledgeBase kb, String name, MultipartFile file, EmbeddingOverride embedding) {
        String ext = extensionOf(name);
        DocumentParser parser = parsers.get(ext);
        if (parser == null) {
            throw BizException.badRequest("只支持 .docx、.doc、.txt、.md 文件");
        }
        if (file.isEmpty()) {
            throw BizException.badRequest("文件为空");
        }
        if (file.getSize() > upload.maxFileSizeBytes()) {
            throw BizException.badRequest("文件超过 " + upload.maxFileSizeMb() + "MB");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw BizException.badRequest("读取上传文件失败");
        }
        checkMagic(ext, content);

        // 同步解析：损坏、空内容、编码无法识别的文件在上传时直接拒绝
        List<Block> blocks;
        try {
            blocks = parser.parse(content);
        } catch (ParseException e) {
            throw BizException.badRequest(e.getMessage());
        }
        int charCount = blocks.stream().mapToInt(Block::charCount).sum();
        if (charCount == 0) {
            throw BizException.badRequest("没有解析到文字内容（扫描件或纯图片文档暂不支持）");
        }

        String sha256 = sha256(content);
        if (documentMapper.exists(new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, kb.getId()).eq(Document::getSha256, sha256))) {
            throw BizException.conflict("该知识库中已存在相同内容的文件");
        }

        String storagePath = fileStorage.save(kb.getId(), ext, content);
        Document doc = new Document();
        doc.setKbId(kb.getId());
        doc.setUserId(kb.getUserId());
        doc.setFileName(name);
        doc.setFileType(ext);
        doc.setFileSize(file.getSize());
        doc.setStoragePath(storagePath);
        doc.setSha256(sha256);
        doc.setStatus(Document.PENDING);
        doc.setCharCount(charCount);
        try {
            documentMapper.insert(doc);
        } catch (DuplicateKeyException e) {
            fileStorage.deleteQuietly(storagePath);
            throw BizException.conflict("该知识库中已存在相同内容的文件");
        }
        ingestService.ingestAsync(doc.getId(), doc.getKbId(), blocks, embedding);
        return UploadResult.ok(name, doc.getId());
    }

    public Document requireOwned(Long docId, Long userId) {
        Document doc = documentMapper.selectById(docId);
        if (doc == null || !Objects.equals(doc.getUserId(), userId)) {
            throw BizException.notFound("文档不存在");
        }
        return doc;
    }

    public void delete(Long userId, Long docId) {
        Document doc = requireOwned(docId, userId);
        // 分块和向量由外键级联删除；处理中的入库任务写入时会因外键失败而自然终止
        documentMapper.deleteById(docId);
        fileStorage.deleteQuietly(doc.getStoragePath());
        kbService.touch(doc.getKbId());
    }

    public void reindex(Long userId, Long docId) {
        Document doc = requireOwned(docId, userId);
        EmbeddingOverride embedding = embeddingModelService.resolveActive(userId);
        String from = doc.getStatus();
        if (Document.PENDING.equals(from) || Document.PROCESSING.equals(from)) {
            throw BizException.conflict("文档正在处理中，请稍后");
        }
        DocumentParser parser = parsers.get(doc.getFileType());
        List<Block> blocks;
        try {
            blocks = parser.parse(fileStorage.read(doc.getStoragePath()));
        } catch (ParseException e) {
            documentMapper.transit(docId, from, Document.FAILED, e.getMessage());
            throw BizException.badRequest(e.getMessage());
        }
        if (documentMapper.transit(docId, from, Document.PENDING, null) == 0) {
            throw BizException.conflict("文档状态已变化，请刷新后重试");
        }
        ingestService.ingestAsync(docId, doc.getKbId(), blocks, embedding);
    }

    /**
     * 按当前配置的向量模型重建整个知识库的索引：先把知识库记录的模型和维度更新为当前配置，
     * 再把全部文档重新解析并提交异步入库。更换向量模型后必须执行。
     */
    public int reindexKb(Long userId, Long kbId) {
        kbService.requireOwned(kbId, userId);
        List<Document> docs = documentMapper.selectList(new LambdaQueryWrapper<Document>().eq(Document::getKbId, kbId));
        if (docs.stream().anyMatch(d -> Document.PENDING.equals(d.getStatus()) || Document.PROCESSING.equals(d.getStatus()))) {
            throw BizException.conflict("有文档正在处理中，请等处理完成后再重建");
        }
        kbService.useCurrentEmbedding(userId, kbId);
        int submitted = 0;
        for (Document doc : docs) {
            try {
                reindex(userId, doc.getId());
                submitted++;
            } catch (BizException e) {
                log.warn("文档 {} 重建失败：{}", doc.getId(), e.getMessage());
            }
        }
        return submitted;
    }

    public List<DocChunk> chunks(Long userId, Long docId) {
        requireOwned(docId, userId);
        return chunkMapper.selectList(new LambdaQueryWrapper<DocChunk>()
                .eq(DocChunk::getDocId, docId)
                .orderByAsc(DocChunk::getChunkIndex));
    }

    public ChunkVO chunk(Long userId, Long chunkId) {
        DocChunk chunk = chunkMapper.selectById(chunkId);
        if (chunk == null) {
            throw BizException.notFound("该来源已被删除");
        }
        Document doc = requireOwned(chunk.getDocId(), userId);
        return new ChunkVO(chunk.getId(), doc.getId(), doc.getFileName(), chunk.getChunkIndex(),
                chunk.getHeadingPath(), chunk.getSourceType(), chunk.getContent());
    }

    public record ChunkVO(Long id, Long docId, String docName, Integer chunkIndex, String headingPath,
                          String sourceType, String content) {
    }

    /** 文件头校验，防止修改扩展名冒充。 */
    private static void checkMagic(String ext, byte[] content) {
        FileMagic magic = FileMagic.valueOf(content);
        boolean ok = switch (ext) {
            case "docx" -> magic == FileMagic.OOXML;
            case "doc" -> magic == FileMagic.OLE2;
            case "txt", "md" -> magic != FileMagic.OOXML && magic != FileMagic.OLE2 && magic != FileMagic.PDF
                    && !containsNul(content);
            default -> false;
        };
        if (!ok) {
            throw BizException.badRequest("文件内容与扩展名不符或文件已损坏");
        }
    }

    private static boolean containsNul(byte[] content) {
        int n = Math.min(content.length, 8192);
        for (int i = 0; i < n; i++) {
            if (content[i] == 0) {
                return true;
            }
        }
        return false;
    }

    /** 小写扩展名；.markdown 与 .md 视为同一种类型。 */
    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.equals("markdown") ? "md" : ext;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
