# 농가온 시세 (NongGaOn)

가락시장·강서시장 도매시장 경매 시세와 도매법인(청과)별 낙찰가를 제공하는 안드로이드 앱 + 시세 수집 서버.

- 품목: 당근, 양파, 고구마, 감자, 양배추, 마늘
- 데이터 출처
  - 서울시농수산식품공사 유통정보시스템 (가락·강서시장 경매제 품종별가격, 법인별가격)
  - 한국청과 당일시세현황 (마늘 등 BIX5에 없는 품목 폴백 및 출처 병기)

## 구성

```
app/        안드로이드 앱 (Kotlin + Jetpack Compose, Material3)
server/     시세 수집 서버 (Python FastAPI, Docker)
.github/    GitHub Actions 릴리즈 워크플로
screenshots/ UI 캡처 이미지
```

앱은 직접 외부 사이트를 호출하지 않습니다. `server/`가 상류(BIX5 대시보드 API, 한국청과)를 수집·캐싱해
정규화된 JSON API를 제공하고, 앱은 서버 장애 시 Room 로컬 캐시로 폴백합니다.

## 서버 API

| 엔드포인트 | 설명 |
|---|---|
| `GET /health` | 헬스체크 |
| `GET /api/v1/meta` | 서버 상태, 시장별 최신 거래일 |
| `GET /api/v1/summary?market=GARAK\|GANGSEO` | 기준일 품목별 대표 시세 |
| `GET /api/v1/prices?market=&item=&days=&grade=` | 가격 시계열 |
| `GET /api/v1/prices/range?market=&item=&start=&end=&grade=` | 기간 조회 |
| `GET /api/v1/grades?market=&item=&date=` | 등급별 가격 |
| `GET /api/v1/corps?market=&item=&date=` | 도매법인별 평균/최고/최저가 |
| `GET /api/v1/sources` | 데이터 출처 및 청과법인 링크 |
| `GET /api/app/latest` | GitHub 최신 릴리즈 프록시 (앱 자동 업데이트용) |

품목별 대표 거래단위는 서버가 품목 힌트(예: 양파 20kg)와 매칭해 선택합니다.
마늘은 가락 BIX5 가격추이에 없어 한국청과 당일시세(반입량 가중평균)로 폴백하며 `source` 필드에 출처를 명시합니다.
법인별가격 응답에 동아청과는 포함되지 않아(공개 항목 없음) 앱에 표시되지 않습니다.

## 서버 배포 (crazyoh-server)

```bash
# 서버에서
cd ~/apps/nonggaon-server
docker compose up -d --build
curl http://127.0.0.1:8090/health
```

- 포트 `8090`, 데이터 볼륨 `./data` (SQLite 캐시)
- 관리자 캐시 비우기: `POST /api/admin/cache/clear` + 헤더 `X-Admin-Token` (`.env`의 `ADMIN_TOKEN`)

로컬 개발:

```bash
cd server
pip install -r requirements.txt
python -m uvicorn app.main:app --host 127.0.0.1 --port 8090
```

## 안드로이드 앱 빌드

요구 환경: JDK 17+, Android SDK 35

```bash
./gradlew assembleDebug     # 디버그 (applicationId: .debug 접미사)
./gradlew assembleRelease   # 릴리즈 (서명 설정 필요, 아래 참조)
```

`local.properties`에 `sdk.dir`를 지정해야 합니다(GitHub Actions에서는 자동).

기본 시세 서버 주소는 `https://nonggaon.dalbear.com` (crazyoh-server의 Caddy 리버스프록시 경유)이며
앱 설정 → 시세 서버에서 변경할 수 있습니다. LAN(`192.168.1.201:8090`)·Tailscale 주소도 허용돼 있습니다.

## 자동 업데이트 (GitHub 릴리즈)

- 앱 시작 시(6시간 간격, 설정에서 끌 수 있음) 최신 릴리즈를 확인합니다.
  시세 서버 `/api/app/latest` 프록시를 우선 조회하고, 실패 시 GitHub API를 직접 조회합니다.
- 새 버전이 있으면 릴리즈 노트와 함께 다운로드 → 설치를 안내합니다(APK 설치 권한 필요).

새 버전 배포:

1. `app/build.gradle.kts`의 `versionName`/`versionCode`를 올립니다.
2. 커밋 후 태그를 올립니다: `git tag v1.1.0 && git push origin main --tags`
3. GitHub Actions `Release` 워크플로가 서명된 APK(`nonggaon-v{버전}.apk`)를 빌드해 릴리즈에 업로드합니다.

### 릴리즈 서명 (중요)

- 서명 키스토어는 GitHub Secrets(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`)로 주입됩니다.
- **키스토어 파일과 비밀번호를 분실하면 이후 버전 업데이트가 불가능해집니다.** 안전한 곳에 백업하세요.
- 로컬 릴리즈 빌드 시에는 루트 `keystore.properties`(gitignore 대상)와
  `app/release.keystore`가 필요합니다.

## 앱 기능

- 오늘의 시세: 가락/강서 탭, 6품목 카드(평균 낙찰가·전일대비·최고/최저·스파크라인), 당겨서 새로고침
- 품목 상세: 기간별(7/30/90일) 차트, 거래 단위 선택, 등급별 가격, 전일/7일/전년 대비, 법인별 상위 비교
- 법인비교: 도매법인별 기준일 평균 낙찰가 막대 비교
- 설정: **글자 크기 모드(보통/크게/아주 크게, 즉시 전역 적용)**, 서버 주소 변경·연결 테스트,
  자동 업데이트 확인, 캐시 관리, 데이터 출처

## 주의

본 앱의 시세는 각 도매시장·법인의 공개 자료를 수집한 참고 정보입니다.
실제 계약·납품의 기준 자료나 손해배상 등 증빙 자료로 사용할 수 없으며,
출처: 서울시농수산식품공사 유통정보, 한국청과입니다.
