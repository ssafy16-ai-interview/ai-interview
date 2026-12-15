# MEDIA-01 Google Cloud Storage 연결

실계정의 첫 답변을 녹화하면 브라우저가 최대 8 MiB씩 나눠 API로 보낸다. Spring은 조각의 SHA-256과 GCS 전송용 CRC32C를 확인한다. 이전 요청이 이미 객체를 만들었다면 같은 이름·크기·형식·CRC32C인지 확인해 이어간다. 원본의 크기·길이·SHA-256·객체 키가 DB에 저장되면 업로드가 완료된다. 앱은 원본 확정 뒤 30일이 지난 영상에는 재생 주소를 발급하지 않는다.

## 버킷을 만든 뒤 연결하기

1. Google Cloud 프로젝트에서 Cloud Storage와 IAM Service Account Credentials API를 사용할 수 있게 한다. 비공개 범용 버킷을 만들고 공개 액세스 차단과 균일한 버킷 수준 액세스를 적용한다. 앱에 넣을 값은 버킷 이름이다.
2. Compute Engine의 API 서버에 적용할 서비스 계정을 만든 뒤 VM에 연결한다. 버킷 범위에서 `storage.objects.create`, `storage.objects.get`, `storage.objects.delete` 권한을 부여하고(사전 정의 역할은 `roles/storage.objectUser`. `objectCreator`와 `objectViewer`만으로는 삭제할 수 없다), 재생 주소를 서명하도록 해당 계정에 `iam.serviceAccounts.signBlob` 권한을 부여한다. VM에서 Google API에 접근할 수 있는 범위도 설정한다. 운영 실행 시 Spring은 VM 메타데이터에서 단기 액세스 토큰을 얻는다.
3. API 실행 설정에 Spring 속성 `media.gcs.bucket`과 `media.gcs.signer`를 넣는다. 서명자 값은 앞서 권한을 받은 서비스 계정 이메일이다. GCE Compose는 로컬 오버라이드 파일로 API 컨테이너에 다음 설정을 전달할 수 있다.

   ```yaml
   services:
     api:
       environment:
         SPRING_APPLICATION_JSON: '{"media":{"gcs":{"bucket":"<버킷 이름>","signer":"<서비스 계정 이메일>"}}}'
   ```

   기존 GCE Compose 명령의 파일 목록 끝에 `-f <로컬 오버라이드 파일>`을 추가한다. 별도 Windows 개발 환경에서 실제 버킷을 테스트할 때는 두 속성에 더해 `media.gcs.access-token`으로 권한 있는 단기 OAuth 토큰을 일시적으로 전달할 수 있다. 토큰은 저장소와 로그에 남기지 않는다.

4. 앱은 만료 처리를 실행하고, 버킷 수명 주기는 업로드 성공 직후 DB 저장이 실패하는 등 앱에서 추적하지 못한 객체도 정리한다. `tmp/chunks/`와 `originals/`의 보관 기간을 앱 정책에 맞춘다. Soft Delete나 버전 관리가 켜져 있으면 일반 삭제 후에도 복구본 또는 이전 버전이 남을 수 있으므로 운영 보관 정책과 맞는지 별도로 검증한다. [Cloud Storage Soft Delete](https://docs.cloud.google.com/storage/docs/soft-delete)
5. 실계정으로 짧은 답변을 녹화해 재생 버튼을 연다. 버킷에서 `originals/` 객체, MySQL에서 `media_assets`의 `READY` 행, 다른 계정으로 요청 시 404를 확인한다. 재생 주소 유효 시간은 최대 5분이다.

## 로컬에서 검증한 범위

`MediaServiceTest`와 `MediaUploadIntegrationTest`는 합성 데이터만 사용한다. HTTP 대역과 실제 MySQL을 사용해 전송 응답 유실 후 재시도, 청크 중복, 원본 DB 기록 및 소유권 확인 뒤 V4 서명 요청을 검사했다. Edge의 가상 카메라와 합성 API 응답으로 답변 종료, 저장 실패 후 재시도, 완료 화면에서 재생 주소 요청을 확인했다. 실제 GCS 버킷과 권한이 준비되면 실제 객체 생성과 브라우저 재생을 검증해야 한다.

12-09에는 같은 HTTP 대역으로 GCS 삭제 호출, 저장소 오류 후 재시도, 만료 영상의 재생 차단과 세션 유지, 세션 삭제 접수 후 객체·DB 정리를 검증했다. 삭제 응답 204와 이미 없는 객체의 404는 완료로 처리한다. 삭제 시 사용자 접근은 먼저 차단하며, 이미 발급된 서명 URL은 객체 삭제 완료 또는 URL 만료까지 유효할 수 있다.

## 운영에서 확인한 삭제 (12-15)

운영 런타임 서비스 계정에 `objectCreator`와 `objectViewer`만 있어 GCS 삭제가 모두 실패했다. 세션 삭제 작업 7건이 세 번 재시도 뒤 `FAILED`로 멈췄고, 이를 기다리던 회원 탈퇴 6건도 끝나지 않았다. 만료 정리도 매 주기 실패했지만 경고 로그에 원인이 없어 바로 알 수 없었다. 버킷에 `roles/storage.objectUser`를 추가하고 실패한 세션 삭제 작업을 `QUEUED`·`attempt=0`으로 되돌리자 세션 7건, 탈퇴 6건, 취소 원본 4건의 삭제가 모두 끝났다. 이후 정리 실패 경고에는 저장소 응답 코드(예: `HTTP 403`)를 함께 남긴다.

버킷 Soft Delete 보관 기간은 7일이다. 앱이 지운 원본도 이 기간에는 프로젝트 관리자가 복구할 수 있다. 수명 주기 규칙은 `tmp/chunks/` 1일, `originals/` 30일이다.

## 공식 API 확인

2026-12-07 확인. Java 21 HTTP 클라이언트와 Cloud Storage JSON API v1, IAM Credentials v1을 사용한다.

- 원본과 청크를 생성할 때 GCS 조건부 생성과 전송 체크섬을 적용한다. [Objects insert](https://cloud.google.com/storage/docs/json_api/v1/objects/insert) · [체크섬 검증](https://cloud.google.com/storage/docs/data-validation)
- 객체 제거는 2026-12-09 확인한 Cloud Storage JSON API v1 `Objects: delete`를 사용한다. [공식 API 문서](https://docs.cloud.google.com/storage/docs/json_api/v1/objects/delete)
- VM 단기 자격 증명으로 API를 호출하고 IAM에 V4 서명을 위임한다. [Compute Engine 자격 증명](https://cloud.google.com/compute/docs/access/authenticate-workloads) · [GCS V4 서명](https://cloud.google.com/storage/docs/access-control/signing-urls-manually) · [IAM signBlob](https://cloud.google.com/iam/docs/reference/credentials/rest/v1/projects.serviceAccounts/signBlob)
