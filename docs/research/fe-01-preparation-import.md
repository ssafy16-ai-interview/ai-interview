# 지원 자료 불러오기 검증

2026-12-11 기준 PDF.js 6.5.438로 PDF 페이지의 텍스트를 읽고 글자가 없는 페이지는 렌더링해 OCR한다. Tesseract.js 7.0.0과 한국어·영어 LSTM 모델은 면접 앱의 정적 리소스로 배포한다. Vite 8 개발 서버와 빌드에 static-copy 4.1.1을 사용한다. 파일은 브라우저에서 처리하며 최대 15 MiB, PDF 10페이지, 추출 본문 16,000자를 지원한다. 사용자에게 문서 텍스트, 요건 및 추천 질문을 보여준다. [PDF.js API](https://mozilla.github.io/pdf.js/api/draft/module-pdfjsLib.html) · [Tesseract.js 로컬 설치](https://github.com/naptha/tesseract.js/blob/master/docs/local-installation.md) · [Vite static copy](https://github.com/sapphi-red/vite-plugin-static-copy)

로컬 브라우저에서 합성 공고 텍스트의 직무·요건 채움, 한글 공고 PNG의 OCR, 텍스트 이력서 PDF와 스캔 PDF를 확인했다. 사진에서 영문 대문자 I를 소문자 l로 인식한 사례가 있어 결과를 직접 수정했다. 수정한 공고 요건과 PDF의 경험 문장이 연습 설정의 질문에 표시되는 것을 확인했다. 실제 지원 문서의 OCR 오류율과 운영 검증은 미확인이다.
