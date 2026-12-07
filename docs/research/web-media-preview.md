# 브라우저 녹화 미리보기

2026-12-06에 브라우저 내장 API의 문서를 확인했다. npm 의존성이나 브라우저 API의 별도 라이브러리 버전은 없다. Edge `158.0.4370.61`에서 합성 카메라·마이크로 녹화와 재생을 확인했다. 실제 장치와 다른 브라우저는 미확인이다.

- [MediaDevices.getUserMedia](https://developer.mozilla.org/en-US/docs/Web/API/MediaDevices/getUserMedia)로 사용자 동의 뒤 카메라와 마이크를 별도로 요청해 장치별 권한 거부와 연결 오류를 표시한다. 같은 장치를 다시 요청해도 다른 장치의 트랙은 유지한다.
- [MediaRecorder](https://developer.mozilla.org/en-US/docs/Web/API/MediaRecorder)는 두 트랙을 한 스트림으로 녹화하고 `dataavailable`과 `stop` 이벤트로 녹화 데이터를 회수한다. 코덱은 브라우저 기본값으로 선택한다.
- [URL.revokeObjectURL](https://developer.mozilla.org/en-US/docs/Web/API/URL/revokeObjectURL_static)로 이전 답변의 링크를 교체할 때와 세션 이탈·탭 종료 시 해당 URL을 해제한다. 미리보기 녹화는 업로드하거나 브라우저의 영구 저장소에 보관하지 않는다.

2026-12-06 MEDIA-02 연동에서는 실계정 첫 질문의 컨테이너를 WebM 또는 MP4 중 브라우저가 지원하는 형식으로 고른다. 선택한 유형을 촬영 시작 API와 브라우저 생성자에 함께 전달하고 브라우저가 세부 코덱을 선택한다. 실험용 계정은 브라우저 기본값을 사용한다. [MediaRecorder 생성자](https://developer.mozilla.org/en-US/docs/Web/API/MediaRecorder/MediaRecorder) · [isTypeSupported](https://developer.mozilla.org/en-US/docs/Web/API/MediaRecorder/isTypeSupported_static)
