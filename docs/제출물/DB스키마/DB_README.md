# 면뽀 DB 제출물

작성일: 2026-12-23
기준 소스: 64cb0265656adaed30185c411a3cf689a25105ad
검증 환경: MySQL 8.4.7, Flyway 12.4.0, JDK 21.0.13.1+2, Windows PowerShell + Docker Desktop Linux 컨테이너

## 1. 파일 구성

| 파일 | 내용 |
| --- | --- |
| Schema.sql | Flyway V1~V10 적용 후 최종 스키마. 서비스 테이블 40개, 컬럼 400개, 외래 키 70개, 계산식 생성 컬럼 6개, 트리거 17개와 인덱스·UNIQUE·CHECK·기본값·주석 |
| SeedData.sql | V7·V8·V10의 필수 기준 데이터. 지표 정의 13행, 가이드 문서 6행, 문서 버전 6행, 청크 19행, 합계 44행 |
| DB_README.md | 적용 순서, 실행 방법, Flyway 연동, 검증 결과와 근거 |

인코딩은 UTF-8(BOM 없음), 줄바꿈은 LF다. MySQL 8.4를 대상으로 하며 MariaDB 호환성은 검증하지 않았다. 문자 집합은 utf8mb4, 기본 collation은 utf8mb4_0900_as_cs, 시각 기준은 UTC다. UUID 식별자 등 일부 컬럼의 ascii/ascii_bin 설정은 원래 정의를 유지했다.

이 패키지는 새 빈 DB에 한 번 적용한다. 계정·권한 생성이나 기존 DB 삭제를 수행하지 않는다. 이전 Spring Session 테이블과 flyway_schema_history는 포함하지 않는다.

## 2. SQL 파일로 복원하기

MySQL 8.4 서버와 mysql 클라이언트가 필요하다. 아래는 Windows PowerShell 예시다. 압축을 푼 폴더에서 실행한다. 주소·포트·계정은 본인의 로컬 개발 환경에 맞춘다. 예시의 root는 DB 생성과 DDL·트리거 생성 권한을 가진 로컬 관리 계정이며 비밀번호는 명령 실행 시 직접 입력한다.

새 이름의 DB를 사용한다. CREATE DATABASE가 이미 존재한다는 오류를 내면 아래 단계로 계속 진행하지 않는다. 기존 프로젝트의 interview DB나 운영 DB에 이 스크립트를 적용하지 않는다.

```powershell
$mysqlArgs = @(
    '--host=127.0.0.1'
    '--port=13306'
    '--user=root'
    '--password'
    '--default-character-set=utf8mb4'
)

mysql.exe @mysqlArgs --execute="CREATE DATABASE interview_submission CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs"
if ($LASTEXITCODE -ne 0) { throw '새 제출용 DB 생성 실패. 대상 DB를 확인하세요.' }

mysql.exe @mysqlArgs --database=interview_submission --execute="SOURCE Schema.sql"
if ($LASTEXITCODE -ne 0) { throw 'Schema.sql 적용 실패. SeedData.sql을 실행하지 마세요.' }

mysql.exe @mysqlArgs --database=interview_submission --execute="SOURCE SeedData.sql"
if ($LASTEXITCODE -ne 0) { throw 'SeedData.sql 적용 실패. 재실행 전에 새 DB의 상태를 확인하세요.' }
```

Linux/macOS에서는 mysql.exe 대신 mysql을 사용한다. SQL 편집기에서는 Schema.sql을 먼저 실행한 다음 SeedData.sql을 실행한다. Schema.sql에는 트리거의 DELIMITER 구문이 있으므로 MySQL 스크립트 실행을 지원하는 도구가 필요하다.

두 파일은 반복 갱신용 스크립트가 아니다. SeedData.sql 재적용은 중복 키 오류를 내며, 이 상황을 무시하도록 실행하지 않는다. Schema.sql의 DDL은 MySQL 특성상 전체를 한 번에 롤백할 수 없으므로 오류가 나면 해당 제출용 DB의 상태를 먼저 확인한다.

## 3. 적용 후 확인

다음 SQL은 방금 생성한 interview_submission DB를 선택한 연결에서 실행한다. flyway_schema_history가 추후 생성되어도 서비스 테이블 집계에서는 제외한다.

```sql
SELECT DATABASE(), VERSION(), @@session.time_zone;

SELECT COUNT(*) AS application_tables
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_type = 'BASE TABLE'
  AND table_name <> 'flyway_schema_history';

SELECT COUNT(*) AS application_columns
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name <> 'flyway_schema_history';

SELECT COUNT(*) AS foreign_keys
FROM information_schema.referential_constraints
WHERE constraint_schema = DATABASE();

SELECT COUNT(*) AS triggers
FROM information_schema.triggers
WHERE trigger_schema = DATABASE();

SELECT COUNT(*) AS generated_columns
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND generation_expression <> '';

SELECT 'metric_definitions' AS table_name, COUNT(*) AS row_count FROM metric_definitions
UNION ALL SELECT 'knowledge_documents', COUNT(*) FROM knowledge_documents
UNION ALL SELECT 'knowledge_versions', COUNT(*) FROM knowledge_versions
UNION ALL SELECT 'knowledge_chunks', COUNT(*) FROM knowledge_chunks;

SELECT 'users' AS table_name, COUNT(*) AS row_count FROM users
UNION ALL SELECT 'sessions', COUNT(*) FROM sessions
UNION ALL SELECT 'rounds', COUNT(*) FROM rounds
UNION ALL SELECT 'reports', COUNT(*) FROM reports;
```

예상 결과는 서비스 테이블 40, 컬럼 400, 외래 키 70, 트리거 17, 계산식 생성 컬럼 6이다. 초기 데이터 4개 테이블은 차례대로 13·6·6·19행이며, 사용자·면접·보고서 등 나머지 36개 테이블은 비어 있다. 다른 연결에서도 UTC 시각을 사용하도록 세션 시간대 또는 JDBC 옵션을 맞춘다.

## 4. 앱 실행과 Flyway

### 권장: 새 DB에서 앱이 마이그레이션을 적용

프로젝트 API는 기동 시 Flyway를 실행한다. 앱을 처음 실행할 때는 빈 개발 DB를 준비하고 프로젝트 README의 실행 절차를 따른다. 이 경로에서는 Schema.sql과 SeedData.sql을 수동으로 먼저 적용하지 않는다. V1~V10이 스키마와 기준 데이터를 함께 생성한다.

- 실행 문서: https://github.com/ssafy16-ai-interview/ai-interview/blob/64cb0265656adaed30185c411a3cf689a25105ad/README.md
- 마이그레이션: backend/api/src/main/resources/db/migration/

### 선택: 이미 이 SQL로 복원한 DB를 앱에 연결

이 패키지는 Flyway 관리 이력을 포함하지 않는다. 복원한 비어 있지 않은 DB에 기본 설정의 Flyway를 실행하면 이력 테이블이 없다는 오류가 난다. 이 동작도 이번 검증에서 확인했다.

이 SQL과 SeedData.sql을 모두 적용했고 아래 검증 결과와 같은 새 제출용 DB임을 확인한 경우에만, 최초 앱 기동을 위한 터미널에 다음 설정을 사용한다. 다른 DB에 일괄 적용하는 기본 설정으로 저장하지 않는다.

```powershell
$env:SPRING_FLYWAY_BASELINE_ON_MIGRATE = 'true'
$env:SPRING_FLYWAY_BASELINE_VERSION = '10'
```

MYSQL_URL은 반드시 방금 검증한 제출용 DB를 가리켜야 한다. 예시 JDBC 옵션은 connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true다. DB 비밀번호와 다른 필수 실행 환경은 저장소 README에 따라 로컬 값으로 준비한다.

baseline은 이전 마이그레이션 1~10을 다시 실행하는 과정이 아니라 이 DB의 출발 버전을 10으로 기록하는 과정이다. 기본 baseline 버전 1을 쓰면 V2 이후가 다시 적용될 수 있으므로 버전을 명시한다. 이번 검증에서는 명시적 baseline 10과 baselineOnMigrate=true·버전 10을 각각 실행해 migrate 추가 적용 0건과 validate 통과를 확인했다.

최초 기동으로 flyway_schema_history의 버전 10 기록을 확인한 뒤 위 일회성 환경 변수를 제거한다.

```powershell
Remove-Item Env:SPRING_FLYWAY_BASELINE_ON_MIGRATE
Remove-Item Env:SPRING_FLYWAY_BASELINE_VERSION
```

앱 자체의 전체 기동·브라우저·AI 분석은 이 SQL 패키지 검증 범위에 포함하지 않는다. API와 Worker 실행에는 RabbitMQ 등 저장소가 요구하는 별도 구성도 필요하다.

## 5. 초기 데이터의 의미

- metric_definitions: 비언어 10개와 말하기 3개다. 기존 UNVALIDATED 상태와 검증 전 NULL 기준을 유지한다.
- knowledge_documents / knowledge_versions / knowledge_chunks: 팀 자체 작성 가이드 6개와 버전 6개, 청크 19개다. 기존 저작·출처 설명을 유지한다.
- 지표 ID는 원본 마이그레이션의 UUID()가 생성하므로 실행마다 다르다. 지표의 의미는 metric_key와 definition_version 등 정의 값으로 대조한다. 생성·색인 시각도 새로 생성된다. 가이드의 고정 ID와 본문·체크섬·상태·참조는 원본을 유지한다.
- V8의 lexical-v1 / report-chat-seed-v1 및 READY는 해당 씨앗 자료의 검색 상태다. Qdrant 벡터 컬렉션·임베딩·GCS 객체를 이 SQL이 제공하는 것은 아니다.
- 사용자, 이메일 자격, 비밀번호 해시, OAuth 식별값, refresh 토큰, 면접, 원본 영상, 전사, 개인 보고서, 대화 데이터는 넣지 않았다.

## 6. 수행한 검증

확인일 2026-12-23. 기존 개발 DB와 분리된 전용 MySQL 8.4.7 컨테이너의 tmpfs 저장소에서 실행했다. 프로젝트 Gradle Wrapper로 기존 잠금 의존성을 오프라인 해석했고, 앱과 같은 Flyway 12.4.0 및 JDBC 드라이버로 검증했다. 운영 DB와 기존 개발 DB의 서비스 데이터는 조회하지 않았다.

| 검사 | 결과 |
| --- | --- |
| Flyway 기준 DB 생성 | 원본 V1~V10 총 10개 적용, 현재 버전 10, validate 통과 |
| 제출 SQL 복원 | 다른 빈 DB에 Schema.sql → SeedData.sql 순서로 적용 성공 |
| 구조 대조 | 테이블·컬럼·인덱스 컬럼 순서·제약·키 컬럼·외래 키 규칙·CHECK 식·트리거 정의 8개 범주 일치 |
| 상세 구조 | 테이블 40, 컬럼 400, 외래 키 70, CHECK 247, 트리거 17, 계산식 생성 컬럼 6 |
| 트리거 이식성 | 고정 DEFINER 제거. 실행 계정을 사용하며 본문·실행 시점·순서·SQL 모드·문자 집합 일치. 본문의 CRLF/LF만 정규화해 비교 |
| 기준 데이터 대조 | 4개 테이블 44행의 의미 있는 값·고정 ID·본문·상태·참조 일치. 실행마다 생기는 지표 UUID·시각은 별도로 구분 |
| 개인정보·업무 데이터 | 나머지 36개 테이블 0행 |
| 참조 무결성 | 외래 키 70개 전체의 고아 참조 검사, 0건 |
| 정상 입력 | 합성 사용자 한글 저장·조회, 정상 동의 FK 입력 성공 |
| 잘못된 입력 | 중복 UNIQUE 1062, CHECK 위반 3819, 없는 사용자 FK 1452, 잘못된 보고서 트리거 1644 거절 |
| 트랜잭션 | 합성 검사 데이터를 롤백하고 잔여 사용자 0건 확인. 위 정상·거절·롤백 검사를 기준 DB와 복원 DB 각각 실행 |
| Seed 재적용 | 중복 키 오류 확인, 재적용 전후 전체 행 값 변경 없음 |
| Flyway 이력 처리 | 이력 없는 복원 DB의 기본 migrate 거절 확인. 명시적 baseline 10 및 baseline-on-migrate=true·버전 10 각각 추가 migrate 0건·validate 통과 |
| README의 가져오기 명령 | 세 번째 빈 DB에서 mysql --execute="SOURCE Schema.sql", 이어 SOURCE SeedData.sql 실행. 동일 구조·기준 데이터·고아 참조 0건, README의 확인용 SQL 예상 값 일치 |

기본 스키마의 40개 테이블과 트리거·외래 키는 실제 DB에서 검사했다. 이 결과는 모든 트리거 분기나 전체 서비스의 기능 검증을 의미하지 않는다.

## 7. 생성 방법과 원본

Schema.sql은 새 기준 DB에 Flyway를 적용한 뒤 mysqldump의 --no-data, --triggers, --no-tablespaces, --set-gtid-purged=OFF, --skip-comments, --skip-add-drop-table, --skip-lock-tables 옵션을 사용해 추출했다. flyway_schema_history와 특정 계정의 DEFINER를 제외했다. CREATE TABLE만 모은 수작업 요약이 아니라 실제 최종 제약·인덱스·트리거 정의를 담았다.

SeedData.sql은 원본 V7__nonverbal_metrics.sql → V8__report_chat_seed_knowledge.sql → V10__speech_metrics.sql 순서의 SQL과 UTC·UTF-8·트랜잭션 구문으로 구성했다. 배포된 마이그레이션 파일은 수정하지 않았다.

파일 무결성 확인용 SHA-256:

```text
Schema.sql    705e5ad3a935efc8033e681004a5c1925f038d1aa3a54da0c6d27b2cceb17345
SeedData.sql  67f7ad2f03a1a28df0549e651c6d8ce6c52a4f1eb3623cc5abe12ba0e226cddf
```

공식 문서 확인일 2026-12-23:

- MySQL 8.4 mysqldump: https://dev.mysql.com/doc/refman/8.4/en/mysqldump.html
- Flyway Java API: https://documentation.red-gate.com/fd/api-java-277579358.html
- Flyway baseline-on-migrate: https://documentation.red-gate.com/fd/flyway-baseline-on-migrate-setting-277578974.html
- Spring Boot 4.1.3의 spring-boot-flyway JAR 설정 메타데이터에서 baseline-on-migrate 기본 false, baseline-version 기본 1을 확인했다.
