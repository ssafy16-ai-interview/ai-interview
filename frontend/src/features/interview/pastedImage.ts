// 채용공고 캡처를 본문 칸에 바로 붙여넣을 때 쓴다. 파일 불러오기와 같은 OCR 경로로 넘긴다.
const PASTED_IMAGE_TYPES: Record<string, string> = { 'image/png': 'png', 'image/jpeg': 'jpg', 'image/webp': 'webp' }

/** 붙여넣기 데이터 중 필요한 부분(DataTransfer 와 같은 모양). */
export interface PastedData {
  getData(format: string): string
  readonly files: ArrayLike<File>
}

/**
 * 붙여넣은 내용에 글이 없고 PNG·JPG·WebP 이미지가 있으면 그 이미지를 돌려준다.
 * 글이 함께 있으면(웹 페이지 본문 복사 등) 평소처럼 글을 붙여넣도록 null 을 돌려준다.
 * 캡처 이미지는 파일 이름이 없거나 "image.png" 라서 형식에 맞는 이름을 새로 붙인다.
 */
export function pastedImage(data: PastedData | null | undefined): File | null {
  if (!data || data.getData('text/plain').trim()) return null
  for (const file of Array.from(data.files)) {
    const extension = PASTED_IMAGE_TYPES[file.type]
    if (extension) return new File([file], `pasted-posting.${extension}`, { type: file.type })
  }
  return null
}
