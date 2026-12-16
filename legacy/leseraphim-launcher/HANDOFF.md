# 인수인계 문서 — LeSeraphim 런처 (LSPosed 모듈)

다른 계정/새 대화에서 이어서 작업할 때 이 문서를 먼저 읽게 하세요.
("jangsangin/modelchange 저장소의 HANDOFF.md 읽고 이어서 해줘" 라고 하면 됨)

## 1. 프로젝트 개요
- **목적:** ColorOS 17 시스템 홈 앱(`com.android.launcher`, 17.5.5 중국판 기준)에 云漾(유료 런처 모듈)의 프리미엄 기능과 같은 기능을 **직접 새로 구현**. 云漾 코드는 쓰지 않고 순정 런처를 분석해서 만듦.
- **기기:** 원플러스 15 중국판(PLK110), ColorOS 17, KernelSU 루팅, LSPosed + CorePatch.
- **사용자 선호:** 항상 한국어로만 답변. 설정 화면은 ColorOS(COUI) 카드 스타일, 수치는 슬라이더. 제작자 표기 "Powered By LeSeraphim".
- **빌드:** GitHub Actions(`.github/workflows/build.yml`) → `latest` 릴리스에 `LeSeraphimLauncher.apk` 자동 업로드.
  - 받기: https://github.com/jangsangin/modelchange/releases/download/latest/LeSeraphimLauncher.apk
  - 빌드마다 서명 키가 바뀜(debug 키) → 업데이트 설치에 CorePatch 필요.
- **설정 공유:** 모듈 앱이 `MODE_WORLD_READABLE` 로 저장(`xposedsharedprefs`), 후킹 쪽은 `XSharedPreferences`. 런처 시작 때 한 번 읽으므로 바꾼 뒤 "런처 재시작"(su → `am force-stop com.android.launcher`) 필요.
- **진단:** 모든 후킹이 LSPosed 로그에 `LeSeraphimLauncher: ... hook ok / failed` 를 남김. 문제 생기면 사용자에게 LSPosed 로그 zip을 받아 이 줄을 확인.

## 2. 파일 구조
- `app/src/main/java/com/leseraphim/launcher/MainHook.java` — 모든 후킹
- `Prefs.java` — 설정 키, 곡선 프리셋 이름, 자유 폴더 허용 크기
- `MainActivity.java` — 설정 화면(메인 → 애니메이션 / 하단 바 / 폴더)
- `ui/` — `Theme`(밝은/어두운 색), `Ui`(큰 제목·섹션·카드·항목), `CouiSwitch`, `CouiSlider`

## 3. 구현된 기능과 후킹 지점 (17.5.5)
| 기능 | 상태 | 후킹 지점 |
|---|---|---|
| 등장(잠금 해제) 애니메이션 끄기 | ✅ 확인됨 | `SystemProperties.getBoolean("debug.launcher.disable_unlock_animation")` → true. 런처 자체 분기(`OplusWorkspace.onScreenLockStateChange` 의 isUnLockAnimDisable) 사용 |
| 레이어 애니메이션 수정 | ✅ 확인됨 | `anim.floatingdrawable.ExtentedDrawableBlackList.PKG_ICON_DISABLE` 목록 비움 + `getPKG_ICON_DISABLE()` |
| 앱 애니메이션 곡선 | ✅ 동작 | 창 스프링 채널 설정 메서드 `(SpringChannel, float 응답, float 감쇠)` 의 인자 변경. 클래스는 `AppLaunchAnimRunner.getAnimation()` 반환 타입(17.5.5에선 `nj2`)으로 찾음 |
| 하단 바 아이콘 최대 개수 | ✅ 확인됨 | `hotseat.expand.ExpandConfig.getHotseatNormalItemsMaxCountBy(ZZ)I` 결과 + (설정값-5). 격자 칸 수 `OplusInvariantDeviceProfile.numShownHotseatIcons` 도 올림(`updateNumShownHotseatIcons`, `initGridExt` 후). 호출부 deoptimize |
| 폴더 크기별 모서리 | ✅ 확인됨 | `folder.OplusPreviewBackground.updateParamsBeforeSetup` 후 `mRadius` × 비율, `setup(8인자)` 후 `mBgView.setMRadius` / `mBgDrawable.setCornerRadius` 재적용 |
| 자유 폴더 (드래그로 크기 변경) | ✅ 크기 변경 확인됨 | `com.android.launcher.layout.ItemResizeFrame.visualizeResizeForDelta(II)` 를 폴더(`FolderIcon`)일 때 대신 처리. 크기 관리자는 ItemResizeFrame 의 관리자 타입 필드(17.5.5 `F0:Lde9;`). 반영 단계는 관리자 클래스의 시그니처로 찾음: 공간 확인 `(IIII)Z`, 크기 반영 `(IIII)V`, 애니메이션 `(IIFFZ)V`. 손 뗄 때 `(0,0)` 호출은 무시 |
| 자유 폴더 미리보기 아이콘 배치 | 🧪 테스트 필요 | `FolderInfo.getPreviewColumn/Row`, `SizeSpacingConfig.getItemColumnBySpan/RowBySpan(IIZ)` — 새 크기(3×1→4열, 4×1→6열, 3×2→4열×3행)만 변경 |

허용 폴더 크기: 1×1, 1×2, 2×1, 2×2, 3×1, 4×1, 3×2 (가로×세로).

## 4. 분석 메모
- 순정 17.5.5는 런처 코드 대부분이 이름이 살아 있음. 난독화된 것(`nj2`, `de9`, `ei5` 등)은 **이름 있는 클래스의 메서드 반환 타입/필드 타입/시그니처로 찾는 방식**으로 버전 변화에 대비함.
- 창 열기/닫기는 곡선이 아니라 스프링 7채널(응답 시간 ms, 감쇠비). 프리셋 세트는 `Lna/Lzf2/Lzp2`(인터페이스 `Lq3c`) 가 애니메이션 종류별 `Lxl4` 를 돌려줌.
- 폴더 미리보기 규칙: 순정은 가로 2칸 이상이면 3열, 세로 2칸 이상이면 3행 고정.
- 하단 바 비확장(바 폰) 모드: `HotseatResizeHelper.updateBarPhoneIcon` → 아이템 폭 `jg4.c(개수)`.
- 분석 도구: 이 환경엔 디컴파일러가 없어서 자체 작성한 dex 역어셈블러(Python)로 분석함. 새 대화에서 네트워크가 허용되면 jadx/baksmali 사용 가능.

## 5. 남은 작업 / 다음 후보
- [ ] 자유 폴더 미리보기 배치 실기기 확인 (3×1·4×1·3×2 에 앱 4개 이상 넣어보기)
- [ ] 자유 폴더: 테두리가 손가락을 부드럽게 따라오게(현재는 칸 단위로 딱딱 바뀜), 왼쪽/위 손잡이 방향 처리
- [ ] 云漾 프리미엄 목록 중 남은 것: 폴더 표시기 모서리, 전체 너비 폴더의 가로 앱 수, 홈 아이콘 X·Y 간격, 아이콘 크기 무단계, 앱 이름 여러 줄/크기/그림자, 위젯 모서리, 하단 바 배경 너비·높이·모서리, 하단 바 터치 광원, 검색 버튼 모서리·위치, 최근 작업(지우기 버튼 스타일, 카드 길게 누르기, 점 3개 숨기기, 카드 배경 투명도, 메뉴 사용자 지정), 바로가기 메뉴(배경 불투명도, 모서리, 사용자 지정)
- 사용자 방침: 유료 기능을 크랙/추출하지 않고 순정 런처 분석으로 새로 구현.

## 자유 폴더 미리보기 (2026-11-30 갱신)
- 새 크기(3×1·4×1·3×2)는 `OplusClippedFolderIconLayoutRule.init(Context,int[],int[],float,boolean)` after 훅에서
  mBaselineIconSize/Scale, mPreviewPaddingX/Y, mPreviewSubIconGapX/Y, mStacked* 를 직접 계산해 넣음 (`relayoutPreview`).
  위치식: x = padX + gapX + col·(size + 2·gapX) (computePreviewItemDrawingParams).
- 예전 `getContentPadding` 덮어쓰기는 제거: getPreviewIconSize 가 (w − factor·pad)/n 이라 큰 pad 를 주면 아이콘 크기가 0 이하 → 3×2 아이콘 사라짐의 원인이었음.
- 손을 뗀 뒤 600ms 후 순정 `FlexibleFolderIcon.onItemSizeChanged()` 로 미리보기 재구성 (순정은 타입이 바뀔 때만 재구성).
- ONextBox(jangsangin-patch-1)의 LauncherFreeFolder.kt 에도 동일 반영.
