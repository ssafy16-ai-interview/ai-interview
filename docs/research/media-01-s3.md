# AWS S3를 처음 연결하기

이 프로젝트에서 S3는 녹화 파일을 저장하고, MySQL은 파일 위치와 크기, 체크섬, 상태를 저장한다. 영상은 Vue에서 Spring API를 거쳐 전송하므로 S3에 브라우저 CORS 규칙을 추가할 필요가 없다.

## 1. 버킷 만들기

1. AWS 콘솔의 검색창에서 **S3**를 열고 오른쪽 위에서 사용할 리전을 선택한다. 서울을 선택하면 리전 코드는 `ap-northeast-2`다.
2. **General purpose buckets → Create bucket**을 누른다. 다른 AWS 계정과 겹치지 않는 버킷 이름을 정한다. 예를 들어 `ai-interview-dev-<고유문자>`를 사용할 수 있다.
3. **Object Ownership**은 **Bucket owner enforced**, **Block all public access**는 활성화 상태로 둔다. 이 개발 버킷의 **Bucket Versioning**은 비활성화하고 **Default encryption**은 **SSE-S3**를 선택한다.
4. **Create bucket**을 누르고 버킷 이름과 리전을 기록한다. 업로드 시 객체가 생성되므로 폴더를 미리 만들지 않아도 된다. [AWS 버킷 생성 공식 안내](https://docs.aws.amazon.com/AmazonS3/latest/userguide/create-bucket-overview.html)

## 2. 영상 보관 규칙 만들기

버킷의 **Management → Lifecycle rules → Create lifecycle rule**에서 규칙을 두 개 추가한다. 각각 **Limit the scope of this rule using one or more filters**에서 접두사를 입력하고 **Expire current versions of objects**를 선택한다.

| 규칙 | Prefix | 생성 후 만료 |
| --- | --- | --- |
| 임시 영상 조각 | `tmp/chunks/` | 1일 |
| 완성된 원본 | `originals/` | 30일 |

수명 주기 만료는 AWS가 비동기로 처리한다. 앱은 재생 요청 시 DB의 만료 시각도 확인한다. [AWS 수명 주기 규칙 설정](https://docs.aws.amazon.com/AmazonS3/latest/userguide/how-to-set-lifecycle-configuration-intro.html)

## 3. 로컬 앱이 사용할 AWS 로그인 만들기

1. 콘솔에서 **IAM Identity Center**를 열어 조직 인스턴스를 활성화한다. 처음 만드는 경우 AWS Organizations 구성이 필요할 수 있다. **Users**에서 개발용 사용자를 만들고, **AWS accounts → Permission sets**에서 커스텀 권한 세트를 만든다.
2. 아래 정책의 `YOUR_BUCKET` 두 곳에 만든 버킷 이름을 넣고, 권한 세트의 **Inline policy**에 붙여 넣는다. **AWS accounts**에서 본인의 계정에 해당 사용자와 권한 세트를 할당한다. 앱 권한은 업로드와 읽기에 한정한다. 만료 파일 삭제는 위 수명 주기 규칙이 처리한다.

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Action": ["s3:PutObject", "s3:GetObject"],
    "Resource": [
      "arn:aws:s3:::YOUR_BUCKET/tmp/chunks/*",
      "arn:aws:s3:::YOUR_BUCKET/originals/*"
    ]
  }]
}
```

3. AWS CLI v2가 설치된 VS Code PowerShell 터미널에서 아래 명령을 실행한다. SSO 시작 URL과 SSO 리전은 IAM Identity Center의 **Settings**에서 확인한다. SSO 리전은 버킷 리전과 다를 수 있다. 기본 클라이언트 리전에는 버킷 리전을 넣고 프로필 이름은 `ai-interview-dev`로 정한다.

```powershell
aws configure sso
aws sso login --profile ai-interview-dev
aws sts get-caller-identity --profile ai-interview-dev
```

CLI 로그인은 임시 자격 증명을 사용한다. 키를 프로젝트에 적을 필요가 없다. EC2에 배포할 때는 같은 범위의 권한을 인스턴스 역할에 부여한다. [IAM Identity Center 시작](https://docs.aws.amazon.com/singlesignon/latest/userguide/getting-started.html) · [AWS CLI SSO 프로필](https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-sso.html)

## 4. VS Code에서 Spring과 Vue 실행하기

저장소 루트의 로컬 `.env`에 만든 버킷 이름과 리전을 넣는다.

```dotenv
S3_BUCKET=YOUR_BUCKET
AWS_REGION=ap-northeast-2
```

백엔드를 실행할 **같은 터미널**에서 프로필을 선택한 뒤 README의 MySQL·Spring 실행 명령을 실행한다. 프로필이나 환경 변수를 바꿨다면 실행 중인 Spring을 다시 시작한다.

```powershell
$env:AWS_PROFILE = 'ai-interview-dev'
```

다른 PowerShell 터미널에서는 `cd frontend` 다음 `npm.cmd run dev`를 실행한다. [로컬 실행 절차](../../README.md)

## 5. 저장 확인하기

1. 이메일 계정으로 로그인하고 첫 질문에서 촬영·저장에 동의한다. 몇 초간 녹화한 뒤 **답변 종료**를 누른다. 영상 업로드가 성공하면 예시 피드백 화면이 열린다.
2. AWS 콘솔의 버킷 **Objects**에서 `originals/` 아래에 영상 객체가 생겼는지 확인한다.
3. VS Code에서 MySQL SQL 탭을 열고 아래 조회를 실행한다. `READY` 행의 `object_key`가 S3에서 본 경로와 같아야 한다.

```sql
SELECT a.round_id, a.status, a.object_key, a.mime_type, a.size_bytes,
       a.duration_ms, a.checksum, a.expires_at
FROM media_assets a
WHERE a.kind = 'ORIGINAL_VIDEO'
ORDER BY a.created_at DESC
LIMIT 10;
```

`STORAGE_UNAVAILABLE`이면 Spring을 시작한 터미널에서 프로필 로그인, 버킷 이름, 리전, 객체 권한을 확인한다. 촬영 탭을 계속 열어 둔 상태라면 **저장 다시 시도**로 이어갈 수 있다.

## 확인한 라이브러리와 API

2026-12-07 확인. AWS SDK for Java `2.59.3`의 S3 클라이언트, 기본 자격 증명 체인, S3 서명 GET을 사용한다. SDK의 SSO 프로필 사용을 위해 `sso`와 `ssooidc` 모듈을 같은 BOM 버전으로 맞췄다. [S3 Java 예제](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/java_s3_code_examples.html) · [기본 자격 증명 체인](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html) · [S3 SDK 버전](https://central.sonatype.com/artifact/software.amazon.awssdk/s3/2.59.3)
