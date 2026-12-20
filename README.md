# 농가온 시세 (NongGaOn)

가락·강서시장을 포함한 전국 공영도매시장 경매 시세와 도매법인(청과)별 낙찰가를 제공하는 안드로이드 앱 + 시세 수집 서버.

- 품목: 당근, 양파, 고구마, 감자, 양배추, 마늘 + 딸기, 감귤, 오이, 깻잎, 시금치, 토마토, 대파, 사과
  - 확장 8품목은 가락·강서(BIX5) 전용입니다. 전국 공영도매시장·산지공판장(aT)은 품목코드 매핑이 있는 기본 6품목만 수집합니다.
- 시장
  - 가락시장·강서시장 — 서울시농수산식품공사 유통정보(BIX5) 경매제 품종별가격·법인별가격·경매결과(등급별)
  - 전국 공영도매시장 30개(수원·안양·안산·구리·인천남촌·인천삼산·순천·광주·대전·대구·부산·울산·춘천·강릉 등) — aT 도매유통정보 실시간 경매
  - 산지공판장 — aT 산지공판장 OpenAPI (일 100건 호출 제한 → 배치 수집 후 캐시 제공)
  - 마늘 등 BIX5에 없는 품목은 한국청과 당일시세로 폴백(출처를 `source`에 명시)

## 구성

```
app/        안드로이드 앱 (Kotlin + Jetpack Compose, Material3)
server/     시세 수집 서버 (Python FastAPI, Docker)
  app/      수집 클라이언트(garak·hkck·agromarket) / 공통집계·매칭·TTL(common)
            시장군 서비스(bix_service·national_service·local_service) / 배치(collector) / 캐시(cache)
  tests/    단위 테스트 (unittest)
.github/    GitHub Actions (릴리즈, CI)
screenshots/ UI 캡처 이미지
```

앱은 직접 외부 사이트를 호출하지 않습니다. `server/`가 상류 데이터를 수집·캐싱해
정규화된 JSON API를 제공하고, 앱은 서버 장애 시 Room 로컬 캐시로 폴백합니다.

## 수집·캐시 정책

- **배치 수집기**(`server/app/collector.py`): 서버 기동 시 최신 거래일을, 매일 15:30(KST)에 당일 데이터를 수집해 SQLite에 날짜별로 저장합니다.
  전국 시장은 시장별 최신 거래일을 1회만 탐색(`has_data`)해 그 날과 직전 거래일 요약을 수집하므로, 휴장일에 품목×역탐색 요청이 폭증하지 않습니다.
- 앱 요청은 저장본을 읽어 즉시 응답하며, 배치에서만 상류를 호출합니다(일 100건 제한 보호).
- TTL: 과거 거래일은 영구, 최신 거래일은 장중 30분 / 장 마감(15:30) 후 6시간 / 휴장일 12시간. 빈 결과는 2분만 캐시합니다.
- 전국 도매시장 수집은 사이트가 실제로 반환하는 페이지 크기(50행) 기준으로 다음 페이지를 이어 받습니다. 페이지당 상한(50행)을 넘겨 요청하면 1페이지에서 잘리므로 `SITE_PAGE_SIZE` 상수로 제한합니다.
- 전국 도매시장·산지공판장 데이터는 `aT` 부류/품목 코드로 필터링하고, 품목 매칭은 `matches_item()`(정확한 품목명 또는 "품목(품종)" 품종명) 하나로 통일했습니다.
- 전일 대비(`dayRate`)는 휴장일을 건너뛰어 직전 거래일과 비교합니다 (전국 시장 최대 5일, 산지공판장 최대 4일 전까지 저장본 탐색).

## 서버 API

| 엔드포인트 | 설명 |
|---|---|
| `GET /health` | 헬스체크 |
| `GET /api/v1/meta` | 서버 상태, 가락/강서 최신 거래일 |
| `GET /api/v1/markets` | 지원 시장 목록 (가락·강서 + 전국 30 + 산지공판장). `hasCorporations`로 법인별 비교 가능 시장 표시 |
| `GET /api/v1/summary?market=&date=` | 기준일 품목별 대표 시세(단위별 가격 `units` 포함) |
| `GET /api/v1/prices?market=&item=&days=&grade=` | 가격 시계열 (`grade=ALL` 등급 가중평균) |
| `GET /api/v1/prices/range?market=&item=&start=&end=&grade=` | 기간 조회 (최대 92일) |
| `GET /api/v1/grades?market=&item=&date=` | 등급별(특·상·보통·하) 가격 — 가락/강서 |
| `GET /api/v1/corps?market=&item=&date=` | 도매법인별 평균/최고/최저가 + 등급·거래단위별 법인 가격(`grades`, `gradeUnits`, `gradeSource`, 전일 대비 `dayGap`/`dayRate`) — 가락/강서 |
| `GET /api/v1/corps/trend?market=&item=&corp=&grade=&unit=&days=&date=` | 법인(`corp=ALL`이면 등급 평균)·등급·단위 가격 추이 (최근 1~30일, 경매결과 일별 집계) — 가락/강서 |
| `GET /api/v1/corps/breakdown?market=&item=&corp=&grade=&unit=&date=` | 낙찰 상세: 산지(출하지)·품종·친환경 구분별 평균 경락가/물량 — 가락/강서 |
| `GET /api/v1/market-compare?item=` | 가락·강서(도매법인 평균)와 전국 공영도매시장·산지공판장 평균가 비교 (배치 요약 캐시 기반) |
| `GET /api/v1/auctions?market=&item=&date=` | 일자별 개별 낙찰 내역(행 단위 경락가) |
| `GET /api/v1/sources` | 데이터 출처 및 청과법인 링크 |
| `GET /api/app/latest` | GitHub 최신 릴리즈 프록시. ETag 조건부 요청으로 매 요청 최신 여부를 확인해 새 릴리즈를 지연 없이 노출 (GitHub 장애 시 캐시 폴백) |

- 날짜 파라미터는 `yyyyMMdd` 형식이며 잘못된 값은 400을 반환합니다.
- 법인별가격 응답에 동아청과는 포함되지 않습니다(공개 항목 없음).
- `/api/v1/corps`의 `grades`/`gradeUnits`는 도매시장법인 경매결과(법인·단위·등급별 수량/경락가)에서 **출하자 부여 등급**(특(1등)·상(2등)·보통(3등)·4·8등→하)을 특·상·보통·하로 묶어 거래단위별 거래량 가중평균한 값입니다(등외·없음·무등급 제외). 공사가 경매가격 분포로 산출하는 등급(가격지수용 특·상·보통·하)과는 기준이 다릅니다.
- 거래단위는 거래수량 내림차순 상위 4개(대표 단위 외에는 전체 수량 2% 이상)만 내려줍니다. `gradeUnits` 첫 번째가 대표 단위(`gradeUnit`)입니다.
- 등급별 전일 대비(`dayGap`/`dayRate`, 100=전일 동일)는 직전 거래일(최대 7일 전 탐색)의 같은 단위·등급·법인 가격과 비교하며, 비교 데이터가 없으면 0입니다.
- `/api/v1/corps/trend`는 날짜별 경매결과 집계를 캐시(`auction_grades|v1|...`)해 재사용하고, 조회 날짜를 동시 5개씩 병렬 수집합니다. 데이터가 없는 날짜(휴장일·미거래)는 건너뜁니다.
- `/api/v1/corps/breakdown`은 날짜별 경매결과 원본 캐시(`auction_rows|v1|...`)를 재사용해 산지(`CORP_ORGN_NM`)·품종(`CORP_VRTS_NM`)·친환경 구분(`INJUNG_GUBUN`)별 수량 가중평균과 물량 비중을 반환합니다(상위 8개).
- `/api/v1/market-compare`는 상류 호출 없이 배치가 저장한 요약 캐시만 읽습니다. 품목 목록이 바뀌면 요약 캐시 키 버전(`summary|v4`, `national_summary|v4`, `local_summary|v3`)을 올려 배치가 재계산하도록 합니다.
- 날짜 미지정 `/api/v1/corps`는 해당 날짜에 품목 데이터가 없으면(휴장일·품목 미거래) 최대 7일 전까지 직전 거래일을 찾아 응답합니다. 응답 `date`는 실제 기준 거래일입니다.
- 강서시장 법인별가격 대시보드는 가락 컬럼명을 재사용하므로(서울청과=서부청과, 농협=농협강서공판장, 중앙청과=강서청과) 실제 법인명으로 변환해 표시합니다.
- 관리자 캐시 비우기: `POST /api/admin/cache/clear` + 헤더 `X-Admin-Token` (`.env`의 `ADMIN_TOKEN`)

## 서버 배포 (crazyoh-server)

```bash
# 서버에서
cd ~/apps/nonggaon-server
docker compose up -d --build
curl http://127.0.0.1:8090/health
```

- 포트 `8090`, 데이터 볼륨 `./data` (SQLite 캐시 `cache.db`)
- 환경변수(`.env`, gitignore 대상):
  - `ADMIN_TOKEN` — 관리자 API 토큰
  - `AGROMARKET_API_KEY` — aT 산지공판장 OpenAPI 서비스키. **저장소/앱에 넣지 않고 로그에도 남지 않도록 httpx 로거를 WARNING으로 낮춤.** 키가 노출됐다면 공공데이터포털에서 재발급하세요.
- 리버스프록시: `https://nonggaon.dalbear.com` → Caddy(`appflowy-public-caddy-1`) → `nonggaon-api:8090`

로컬 개발·테스트:

```bash
cd server
pip install -r requirements.txt
python -m unittest discover -s tests -v
python -m uvicorn app.main:app --host 127.0.0.1 --port 8090
```

## 안드로이드 앱 빌드

요구 환경: JDK 17+, Android SDK 35

```bash
./gradlew testDebugUnitTest   # 단위 테스트
./gradlew assembleDebug       # 디버그 (applicationId: .debug 접미사)
./gradlew assembleRelease     # 릴리즈 (서명 설정 필요)
```

`local.properties`에 `sdk.dir`를 지정해야 합니다(GitHub Actions에서는 자동).

- 기본 시세 서버 주소: `https://nonggaon.dalbear.com`
- 주소 폴백: 마지막 성공 주소 → 설정 주소 → 도메인 → LAN(`192.168.1.201:8090`) → Tailscale(`100.115.233.123:8090`) 순으로 자동 시도
- `network_security_config.xml`은 기본 HTTPS 강제이며, 위 서버 IP에 한해서만 cleartext를 허용합니다(CIDR은 Android NSC에서 지원되지 않아 명시 IP만 사용).

## 자동 업데이트 (GitHub 릴리즈)

- 앱을 열거나 다시 돌아올 때마다(ON_RESUME, 최소 1분 간격, 설정에서 끌 수 있음) 최신 릴리즈를 확인합니다.
  시세 서버 `/api/app/latest` 프록시를 우선 조회하고, 실패 시 GitHub API를 직접 조회합니다.
- 서버 프록시는 ETag 조건부 요청(`If-None-Match`)으로 매 요청 GitHub에 최신 여부를 확인합니다.
  변경이 없으면 304(캐시 반환), 새 릴리즈가 올라오면 즉시 갱신된 결과를 반환하므로 캐시 지연이 없습니다.
- 새 버전이 있으면 릴리즈 노트와 함께 다운로드 → 설치를 안내합니다(APK 설치 권한 필요).
- 버전 비교는 숫자 세그먼트 기준(`1.10.0 > 1.9.0`, `1.5 == 1.5.0`).

새 버전 배포:

1. `app/build.gradle.kts`의 `versionName`과 `versionCode`를 올립니다.
2. 커밋 후 태그를 올립니다: `git tag v1.5.2 && git push origin v1.5.2`
3. `Release` 워크플로가 **태그와 `versionName` 일치를 검증**하고, 단위 테스트 → 서명된 APK 빌드 → 릴리즈 업로드(`nonggaon-v{버전}.apk`)를 수행합니다.
   (불일치 시 배포가 중단됩니다 — 앱 업데이트 무한 루프 방지)

### 릴리즈 서명 (중요)

- 서명 키스토어는 GitHub Secrets(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`)로 주입됩니다.
- **키스토어 파일과 비밀번호를 분실하면 이후 버전 자동 업데이트가 불가능합니다.** 안전한 곳에 백업하세요.
- 로컬 릴리즈 빌드 시에는 루트 `keystore.properties`(gitignore 대상)와 `app/release.keystore`가 필요합니다.

## 테스트

- 앱: `FormatTest`(가격·등락·수량·점유율 포맷), `VersionCompareTest`(버전 비교), `MarketTest`(시장 목록·관심 시장 필터), `CorpsResponseTest`(법인별·등급별·추이 응답 파싱), `CompareCsvTest`(CSV 내보내기), `AlertEvaluatorTest`(가격 알림 조건 판정) — `app/src/test`
- 서버: `test_common.py`(등급 가중평균·품목 매칭·집계·TTL·실시간 테이블 파싱), `test_bix_service.py`(법인별 등급·단위 집계, 전일 대비, 가격 추이, 낙찰 상세(산지·품종·친환경), 날짜 폴백, 강서 법인명 매핑), `test_national_service.py`(휴장일 건너뛰기·전일 대비), `test_agromarket_client.py`(50행 페이지네이션), `test_cache.py`(SQLite 캐시) — `server/tests`
- CI(`.github/workflows/ci.yml`): main 푸시/PR마다 앱·서버 단위 테스트 실행

## 앱 기능

- **오늘의 시세**: 시장 선택(가로 스크롤 칩, 서버 `/api/v1/markets` 목록을 캐시해 사용 — 서버에 시장이 추가되면 앱 업데이트 없이 노출), 날짜 선택, 이번 주 등락(주간 리포트) 카드, 14품목 카드(평균·전일대비·전주대비·최고/최저·단위별 평균가·스파크라인), 당겨서 새로고침, 오프라인 캐시 폴백, 전국 시장 가격 비교 진입
- **품목 상세**: 7/30/90일 차트(날짜축·가격축 라벨), 거래 단위 선택, 단위별 가격표, 등급별 가격, 전일/7일/전년 대비, 법인별 상위 비교, 일자별 개별 낙찰 내역
- **법인비교**: 도매법인별 기준일 평균 낙찰가 막대 비교 + 등급(전체/특/상/보통/하) 선택 시 거래단위(10kg/20kg 등) 선택·법인별 가격·전일 대비 등락 배지·수량·점유율 + 등급 분포 카드(평균·물량 비중·전일 대비) + 법인(또는 시장 평균)·등급·단위별 7일/30일 가격 추이 차트 + 낙찰 상세(산지·품종·친환경 구분) + CSV 공유 — 법인별가격·경매결과를 제공하는 가락·강서 시장만 선택지로 표시
- **가격 알림**: 시장·품목·등급·단위·법인(시장 평균 포함)과 목표가(이상/이하) 규칙을 저장하면 WorkManager가 15분마다 확인해 조건 충족 시 하루 1회 로컬 알림(Android 13+ 알림 권한 필요)
- **전국 시장 비교**: 품목별로 가락·강서(도매법인 평균)와 전국 공영도매시장·산지공판장 평균가를 순위·막대로 비교
- **링크**: 참고한 도매시장·청과법인 홈페이지 바로가기
- **설정**: 글자 크기 모드(보통/크게/아주 크게, 즉시 전역 적용), 서버 주소·연결 테스트, 자동 업데이트, 오프라인 캐시 관리, 데이터 출처

## 주의

본 앱의 시세는 각 도매시장·법인의 공개 자료를 수집한 참고 정보입니다.
실제 계약·납품의 기준 자료나 손해배상 등 증빙 자료로 사용할 수 없습니다.
출처: 서울시농수산식품공사 유통정보, 한국청과, aT 도매시장 통합홈페이지·산지공판장 OpenAPI.
