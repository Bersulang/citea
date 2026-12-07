/** 支持上传的文件类型，与后端 DocumentService 的解析器一致 */
export const ACCEPT = ['.md', '.markdown', '.docx', '.doc', '.txt']

/** 界面上的格式说明 */
export const ACCEPT_TEXT = 'Markdown、Word（.docx / .doc）和 .txt'

export function isAccepted(name: string) {
  const dot = name.lastIndexOf('.')
  return dot >= 0 && ACCEPT.includes(name.slice(dot).toLowerCase())
}
