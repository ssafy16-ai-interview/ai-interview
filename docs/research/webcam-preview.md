# FE-01 웹캠 미리보기 근거

2026-12-04 확인. 프로젝트의 최신 Figma S04·S05, Notion 03·04·05 및 C-02를 적용했다.

- [Media Capture and Streams § getUserMedia](https://www.w3.org/TR/mediacapture-streams/#dom-mediadevices-getusermedia): 영상 제약만 요청하고 권한 거부·장치 없음·장치 사용 실패를 구분한다.
- [Media Capture and Streams § MediaStreamTrack](https://www.w3.org/TR/mediacapture-streams/#dom-mediastreamtrack-stop): 타이머 종료, 답변 완료, 라우트 이탈, `pagehide` 때 각 트랙을 끈다. 권한 응답이 이탈 뒤 늦게 도착하면 반환된 트랙을 즉시 해제한다.
- 프론트 테스트와 Edge의 합성 카메라로 검증했다. 실제 웹캠, 마이크, 촬영 품질은 미검증이다.
