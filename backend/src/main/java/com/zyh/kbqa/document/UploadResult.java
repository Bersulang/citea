package com.zyh.kbqa.document;

/** 单个文件的上传结果；批量上传时逐个返回，互不影响。 */
public record UploadResult(String fileName, boolean success, Long docId, String message) {

    public static UploadResult ok(String fileName, Long docId) {
        return new UploadResult(fileName, true, docId, "上传成功，正在建立索引");
    }

    public static UploadResult fail(String fileName, String message) {
        return new UploadResult(fileName, false, null, message);
    }
}
